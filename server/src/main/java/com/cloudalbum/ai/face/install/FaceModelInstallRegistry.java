package com.cloudalbum.ai.face.install;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/** 安装视图注册表：进程内活动任务、阶段化进度、逐文件结果；读取时惰性清理终态快照。 */
@Component
public class FaceModelInstallRegistry {

    public record InstallFileSnapshot(String fileName, String result, long bytes) {
    }

    public record InstallSnapshot(Long taskId, String stage, Integer progress, Long doneBytes, Long totalBytes,
                                  List<InstallFileSnapshot> files, String status, String reloadResult,
                                  String failureCategory, boolean cancelled, long createdAt, long updatedAt) {
    }

    private static final long RETAIN_MS = 10 * 60 * 1000L;

    private final AtomicReference<Long> activeTaskId = new AtomicReference<>();
    private final ConcurrentHashMap<Long, InstallSnapshot> snapshots = new ConcurrentHashMap<>();

    public void begin(Long taskId) {
        long now = System.currentTimeMillis();
        activeTaskId.set(taskId);
        snapshots.put(taskId, new InstallSnapshot(taskId, "DOWNLOAD", null, null, null, List.of(),
                "RUNNING", null, null, false, now, now));
    }

    public void update(Long taskId, String stage, Integer progress, Long doneBytes, Long totalBytes) {
        snapshots.computeIfPresent(taskId, (id, old) -> new InstallSnapshot(id, stage, progress, doneBytes, totalBytes,
                old.files(), old.status(), old.reloadResult(), old.failureCategory(), old.cancelled(),
                old.createdAt(), System.currentTimeMillis()));
    }

    public void files(Long taskId, List<InstallFileSnapshot> files) {
        snapshots.computeIfPresent(taskId, (id, old) -> new InstallSnapshot(id, old.stage(), old.progress(),
                old.doneBytes(), old.totalBytes(), new ArrayList<>(files), old.status(), old.reloadResult(),
                old.failureCategory(), old.cancelled(), old.createdAt(), System.currentTimeMillis()));
    }

    public void finish(Long taskId, String status, String reloadResult, String failureCategory, boolean cancelled) {
        activeTaskId.compareAndSet(taskId, null);
        snapshots.computeIfPresent(taskId, (id, old) -> new InstallSnapshot(id, "DONE", old.progress(),
                old.doneBytes(), old.totalBytes(), old.files(), status, reloadResult, failureCategory, cancelled,
                old.createdAt(), System.currentTimeMillis()));
    }

    public Long activeTaskId() {
        return activeTaskId.get();
    }

    public InstallSnapshot view(Long taskId) {
        cleanup();
        return snapshots.get(taskId);
    }

    private void cleanup() {
        long now = System.currentTimeMillis();
        snapshots.entrySet().removeIf(entry -> !"RUNNING".equals(entry.getValue().status())
                && now - entry.getValue().updatedAt() > RETAIN_MS);
    }
}