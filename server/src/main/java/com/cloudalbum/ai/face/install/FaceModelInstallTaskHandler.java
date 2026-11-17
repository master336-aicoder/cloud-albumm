package com.cloudalbum.ai.face.install;

import com.cloudalbum.ai.face.FaceAuditPublisher;
import com.cloudalbum.ai.face.FaceEngineReloader;
import com.cloudalbum.ai.face.FaceModelDiagnosticsService;
import com.cloudalbum.ai.face.FaceOperationGuard;
import com.cloudalbum.ai.face.ModelRegistry;
import com.cloudalbum.ai.face.OnnxFaceEngine;
import com.cloudalbum.common.task.NonRetryableTaskException;
import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** 人脸模型安装任务：下载 → 校验 → 原子替换 → 热重载；失败不自动重试。 */
@Component
@RequiredArgsConstructor
public class FaceModelInstallTaskHandler implements TaskHandler {

    private final FaceModelSourceCatalog catalog;
    private final FaceModelFileVerifier verifier;
    private final FaceModelDownloader downloader;
    private final FaceModelInstallRegistry registry;
    private final ModelRegistry modelRegistry;
    private final FaceModelDiagnosticsService diagnostics;
    private final OnnxFaceEngine engine;
    private final FaceOperationGuard guard;
    private final FaceEngineReloader reloader;
    private final FaceAuditPublisher audit;

    @Override
    public TaskType type() {
        return TaskType.FACE_MODEL_INSTALL;
    }

    @Override
    public void handle(TaskContext ctx) throws Exception {
        String sourceId = String.valueOf(ctx.payload().getOrDefault("sourceId", ""));
        FaceModelSourceCatalog.SourceSpec spec = catalog.source(sourceId);
        Path dir = modelRegistry.modelDir();
        cleanup(dir);
        try {
            if (spec == null) {
                throw new NonRetryableTaskException("SOURCE_NOT_FOUND", "安装来源未配置");
            }
            List<FaceModelInstallRegistry.InstallFileSnapshot> results = new ArrayList<>();
            boolean replaced;
            replaced = installOne(ctx, spec.detect(), dir.resolve("yunet.onnx"), results);
            replaced |= installOne(ctx, spec.embed(), dir.resolve("mobilefacenet.onnx"), results);
            registry.files(ctx.taskId(), results);
            if (!replaced) {
                if (diagnostics.ready()) {
                    registry.finish(ctx.taskId(), "SUCCEEDED", "SKIPPED", null, false);
                    audit.installResult(null, ctx.taskId(), "SUCCEEDED", null);
                    return;
                }
                registry.update(ctx.taskId(), "RELOAD", null, null, null);
                FaceEngineReloader.ReloadResult reload = reloader.reload(FaceEngineReloader.Trigger.INSTALL, null);
                if (reload.success()) {
                    registry.finish(ctx.taskId(), "SUCCEEDED", "SUCCEEDED", null, false);
                    audit.installResult(null, ctx.taskId(), "SUCCEEDED", null);
                } else {
                    registry.finish(ctx.taskId(), "FAILED", "FAILED", "LOAD_FAILED", false);
                    audit.installResult(null, ctx.taskId(), "FAILED", "LOAD_FAILED");
                    throw new NonRetryableTaskException("LOAD_FAILED", "已安装但引擎加载失败");
                }
                return;
            }
            registry.update(ctx.taskId(), "RELOAD", null, null, null);
            FaceEngineReloader.ReloadResult reload = reloader.reload(FaceEngineReloader.Trigger.INSTALL, null);
            if (reload.success()) {
                registry.finish(ctx.taskId(), "SUCCEEDED", "SUCCEEDED", null, false);
                audit.installResult(null, ctx.taskId(), "SUCCEEDED", null);
            } else {
                registry.finish(ctx.taskId(), "FAILED", "FAILED", "LOAD_FAILED", false);
                audit.installResult(null, ctx.taskId(), "FAILED", "LOAD_FAILED");
                throw new NonRetryableTaskException("LOAD_FAILED", "安装后重载失败");
            }
        } catch (NonRetryableTaskException e) {
            if ("CANCELLED".equals(e.category())) {
                registry.finish(ctx.taskId(), "CANCELLED", null, null, true);
                return;
            }
            registry.finish(ctx.taskId(), "FAILED", null, e.category(), false);
            audit.installResult(null, ctx.taskId(), "FAILED", e.category());
            throw e;
        } finally {
            cleanup(dir);
            guard.end();
        }
    }

    private boolean installOne(TaskContext ctx, FaceModelSourceCatalog.Endpoint endpoint, Path target,
                               List<FaceModelInstallRegistry.InstallFileSnapshot> results) throws Exception {
        FaceModelFileVerifier.FileVerdict verdict = verifier.verify(target, endpoint);
        boolean reinstall = Boolean.TRUE.equals(ctx.payload().get("reinstall"));
        if (verdict.result() == FaceModelFileVerifier.VerdictResult.OK && !reinstall) {
            results.add(new FaceModelInstallRegistry.InstallFileSnapshot(
                    target.getFileName().toString(), "SKIPPED", verdict.bytes()));
            return false;
        }
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            if (isArchive(endpoint)) {
                Path zipPart = target.resolveSibling(target.getFileName() + ".zip.part");
                try {
                    FaceModelDownloader.DownloadResult zip = downloader.downloadTo(endpoint, zipPart, ctx,
                            (percent, done, total) -> registry.update(ctx.taskId(), "DOWNLOAD", percent, done, total));
                    if (endpoint.sha256() != null && !endpoint.sha256().isBlank()
                            && !zip.sha256().equalsIgnoreCase(endpoint.sha256())) {
                        throw new NonRetryableTaskException("CHECKSUM_MISMATCH", "压缩包校验失败");
                    }
                    downloader.extractMember(zipPart, endpoint.member(), endpoint.memberSha256(), part);
                } finally {
                    Files.deleteIfExists(zipPart);
                }
            } else {
                downloader.downloadTo(endpoint, part, ctx,
                        (percent, done, total) -> registry.update(ctx.taskId(), "DOWNLOAD", percent, done, total));
            }
            if (ctx.isCancelled()) {
                throw new NonRetryableTaskException("CANCELLED", "已取消");
            }
            engine.detachForInstall();
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            results.add(new FaceModelInstallRegistry.InstallFileSnapshot(
                    target.getFileName().toString(), "INSTALLED", Files.size(target)));
            registry.files(ctx.taskId(), results);
            return true;
        } catch (Exception e) {
            Files.deleteIfExists(part);
            results.add(new FaceModelInstallRegistry.InstallFileSnapshot(
                    target.getFileName().toString(), "FAILED", 0));
            registry.files(ctx.taskId(), results);
            reattachQuietly();
            throw e;
        }
    }

    private static boolean isArchive(FaceModelSourceCatalog.Endpoint endpoint) {
        return endpoint.member() != null && !endpoint.member().isBlank();
    }

    private void reattachQuietly() {
        try {
            engine.reload();
        } catch (Exception ignored) {
            // 文件可能已不可用，保持状态由失败分类表达
        }
    }

    private void cleanup(Path dir) {
        try (var stream = Files.list(dir)) {
            stream.filter(path -> path.getFileName().toString().endsWith(".part")).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                    // ignore
                }
            });
        } catch (Exception ignored) {
            // ignore
        }
    }
}