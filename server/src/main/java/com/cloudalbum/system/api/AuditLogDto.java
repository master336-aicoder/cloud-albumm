package com.cloudalbum.system.api;

import java.time.Instant;

public record AuditLogDto(Long id, Long actorId, String actionType, String targetType,
                          Long targetId, String detailJson, String ip, Instant occurredAt) {
}