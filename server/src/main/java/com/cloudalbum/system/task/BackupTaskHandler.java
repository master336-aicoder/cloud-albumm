package com.cloudalbum.system.task;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.system.service.BackupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Map;

/** BACKUP 任务：kind=EXPORT 导出包；kind=RESTORE 从指定路径恢复。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BackupTaskHandler implements TaskHandler {

    private final BackupService backupService;

    @Override
    public TaskType type() {
        return TaskType.BACKUP;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        Map<String, Object> payload = context.payload();
        String kind = String.valueOf(payload.getOrDefault("kind", "EXPORT"));
        context.progress(5, 0, 0);
        if ("RESTORE".equals(kind)) {
            Path path = Path.of(String.valueOf(payload.get("path")));
            context.log("restoring from " + path.getFileName());
            Map<String, Object> report = backupService.restore(path);
            context.log("restore finished: " + report);
        } else {
            Path zip = backupService.exportBackup(context.taskId());
            context.log("backup written: " + zip.getFileName());
        }
        context.progress(100, 1, 1);
    }
}