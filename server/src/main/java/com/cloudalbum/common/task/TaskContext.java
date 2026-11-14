package com.cloudalbum.common.task;

import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 处理器运行上下文：进度/取消/日志回调由引擎注入。
 */
public class TaskContext {

    private final Long taskId;
    private final TaskType type;
    private final Long libraryId;
    private final Long backendId;
    private final Map<String, Object> payload;
    private final ProgressSink progressSink;
    private final BooleanSupplier cancelled;
    private final Consumer<String> logger;

    public TaskContext(Long taskId, TaskType type, Long libraryId, Long backendId, Map<String, Object> payload,
                       ProgressSink progressSink, BooleanSupplier cancelled, Consumer<String> logger) {
        this.taskId = taskId;
        this.type = type;
        this.libraryId = libraryId;
        this.backendId = backendId;
        this.payload = payload == null ? Map.of() : payload;
        this.progressSink = progressSink;
        this.cancelled = cancelled;
        this.logger = logger;
    }

    public Long taskId() {
        return taskId;
    }

    public TaskType type() {
        return type;
    }

    public Long libraryId() {
        return libraryId;
    }

    public Long backendId() {
        return backendId;
    }

    public Map<String, Object> payload() {
        return payload;
    }

    public boolean isCancelled() {
        return cancelled.getAsBoolean();
    }

    public void progress(int percent, long done, long total) {
        progressSink.update(percent, done, total);
    }

    public void log(String message) {
        logger.accept(message);
    }

    @FunctionalInterface
    public interface ProgressSink {
        void update(int percent, long done, long total);
    }
}