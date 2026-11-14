package com.cloudalbum.system.api;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.CurrentUser;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.system.service.BackupService;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('OWNER')")
public class BackupController {

    private final TaskSubmitter taskSubmitter;
    private final BackupService backupService;
    private final AppProperties props;

    public record ExportRequest(Boolean includeThumbs) {
    }

    @PostMapping("/backup:export")
    public ResponseEntity<ApiResponse<Map<String, Object>>> export(@AuthenticationPrincipal CurrentUser user,
                                                                   @RequestBody(required = false) ExportRequest request) {
        var ref = taskSubmitter.submit(TaskSpec.of(TaskType.BACKUP, null, null,
                Map.of("kind", "EXPORT", "includeThumbs", Boolean.TRUE.equals(request == null ? null : request.includeThumbs())),
                "backup-export:" + System.currentTimeMillis(), user.id()));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(Map.of("taskId", ref.taskId(), "status", ref.status())));
    }

    @GetMapping("/backup/{taskId}/download")
    public ResponseEntity<FileSystemResource> download(@PathVariable Long taskId) {
        Path path = backupService.pathFor(taskId);
        if (!Files.exists(path)) {
            throw new BizException(ErrorCode.SYS_001, "备份文件不存在或尚未完成");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + path.getFileName() + "\"")
                .header(HttpHeaders.CONTENT_TYPE, "application/zip")
                .body(new FileSystemResource(path));
    }

    @PostMapping("/backup:restore")
    public ResponseEntity<ApiResponse<Map<String, Object>>> restore(@AuthenticationPrincipal CurrentUser user,
                                                                    @RequestParam("file") MultipartFile file)
            throws java.io.IOException {
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.SYS_007, "请上传备份文件");
        }
        Path dir = Path.of(props.getBackupDir()).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        String name = "restore-" + System.currentTimeMillis() + ".zip";
        Path target = dir.resolve(name);
        file.transferTo(target);
        backupService.validateUpload(target);
        var ref = taskSubmitter.submit(TaskSpec.of(TaskType.BACKUP, null, null,
                Map.of("kind", "RESTORE", "path", target.toString()),
                "backup-restore:" + target.getFileName(), user.id()));
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.ok(Map.of("taskId", ref.taskId(), "status", ref.status())));
    }
}