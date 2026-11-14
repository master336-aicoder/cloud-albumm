package com.cloudalbum.common.event;

import java.util.Map;

/** 通用实体变更事件：供 change_log / SSE / 树缓存失效复用。 */
public record EntityChangedEvent(String entityType, Long entityId, Long libraryId, String op,
                                 Map<String, Object> payload) {

    public static EntityChangedEvent upsert(String entityType, Long entityId, Long libraryId,
                                            Map<String, Object> payload) {
        return new EntityChangedEvent(entityType, entityId, libraryId, "UPSERT", payload);
    }

    public static EntityChangedEvent delete(String entityType, Long entityId, Long libraryId) {
        return new EntityChangedEvent(entityType, entityId, libraryId, "DELETE", Map.of());
    }
}