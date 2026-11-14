package com.cloudalbum.common.event;

import java.util.Map;

/**
 * 审计事件：由各业务模块发布，system 模块异步落库，避免业务模块依赖 system。
 */
public record AuditEvent(Long actorId, String actionType, String targetType,
                         Long targetId, Map<String, Object> detail, String ip) {

    public static AuditEvent of(Long actorId, String actionType, String targetType, Long targetId) {
        return new AuditEvent(actorId, actionType, targetType, targetId, Map.of(), null);
    }
}