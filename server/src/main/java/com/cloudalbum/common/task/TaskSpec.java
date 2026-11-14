package com.cloudalbum.common.task;

import java.util.Map;

/**
 * 任务提交描述。idempotencyKey 用于防重复提交（唯一索引兜底）。
 */
public record TaskSpec(TaskType type, Long libraryId, Long backendId,
                       Map<String, Object> payload, String idempotencyKey, Long createdBy,
                       String cursorJson) {

    public static TaskSpec of(TaskType type, Long libraryId, Long backendId,
                              Map<String, Object> payload, String idempotencyKey, Long createdBy) {
        return new TaskSpec(type, libraryId, backendId, payload, idempotencyKey, createdBy, null);
    }
}