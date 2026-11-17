package com.cloudalbum.ai.face.install;

import com.cloudalbum.ai.face.FaceEngineReloader;
import com.cloudalbum.ai.face.FaceModelDiagnosticsService;
import com.cloudalbum.ai.face.ModelRegistry;
import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.CurrentUser;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/** 人脸模型受控安装、取消、重载与离线校验。禁止任何 restart/shutdown 端点。 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FaceModelOperationsController {

    private final FaceModelInstaller installer;
    private final FaceEngineReloader reloader;
    private final FaceModelFileVerifier verifier;
    private final FaceModelSourceCatalog catalog;
    private final ModelRegistry modelRegistry;


    @PostMapping("/ai/models:install")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ResponseEntity<ApiResponse<FaceModelInstallDtos.InstallAccepted>> install(
            @AuthenticationPrincipal CurrentUser user,
            @RequestBody(required = false) JsonNode body) {
        boolean reinstall = false;
        if (body != null && body.isObject()) {
            var names = body.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                if (!"reinstall".equals(name)) {
                    throw new BizException(ErrorCode.COM_002, "不支持自定义下载来源");
                }
            }
            reinstall = body.path("reinstall").asBoolean(false);
        }
        FaceModelInstallDtos.InstallAccepted accepted = installer.submit(user.id(), reinstall);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(accepted));
    }

    @GetMapping("/ai/models/install/{taskId}")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<FaceModelInstallDtos.InstallTaskView> status(@PathVariable Long taskId) {
        return ApiResponse.ok(installer.status(taskId));
    }

    @PostMapping("/ai/models/install/{taskId}:cancel")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<Void> cancel(@PathVariable Long taskId) {
        installer.cancel(taskId);
        return ApiResponse.ok();
    }

    @PostMapping("/ai/models:reload")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ResponseEntity<ApiResponse<FaceModelInstallDtos.ReloadAccepted>> reload(
            @AuthenticationPrincipal CurrentUser user) {
        FaceEngineReloader.ReloadResult result = reloader.reload(FaceEngineReloader.Trigger.MANUAL, user.id());
        if (!result.success()) {
            throw new BizException(ErrorCode.COM_006, "引擎重载失败，请查看后端日志或重启后端");
        }
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(new FaceModelInstallDtos.ReloadAccepted("RELOADING", Instant.now().toString())));
    }

    @PostMapping("/ai/models:verify")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<FaceModelInstallDtos.VerifyResult> verify() {
        if (!catalog.enabled() || catalog.sources().isEmpty()) {
            throw new BizException(ErrorCode.COM_009, "安装来源未配置");
        }
        FaceModelSourceCatalog.SourceSpec spec = catalog.sources().get(0);
        Path dir = modelRegistry.modelDir();
        FaceModelFileVerifier.FileVerdict detect = verifier.verify(dir.resolve("yunet.onnx"), spec.detect());
        FaceModelFileVerifier.FileVerdict embed = verifier.verify(dir.resolve("mobilefacenet.onnx"), spec.embed());
        List<FaceModelInstallDtos.VerifyFileView> files = List.of(
                new FaceModelInstallDtos.VerifyFileView("yunet.onnx", detect.present(), detect.bytes(),
                        detect.result().name()),
                new FaceModelInstallDtos.VerifyFileView("mobilefacenet.onnx", embed.present(), embed.bytes(),
                        embed.result().name()));
        String verdict;
        if (!detect.present() && !embed.present()) {
            verdict = "NOT_INSTALLED";
        } else if (detect.result() == FaceModelFileVerifier.VerdictResult.OK
                && embed.result() == FaceModelFileVerifier.VerdictResult.OK) {
            verdict = "OK";
        } else {
            verdict = "DEGRADED";
        }
        return ApiResponse.ok(new FaceModelInstallDtos.VerifyResult(verdict, files));
    }
}