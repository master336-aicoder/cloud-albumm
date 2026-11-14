package com.cloudalbum.acc.api;

import java.time.Instant;

public record SessionDto(String id, String ip, String userAgent,
                         Instant createdAt, Instant lastSeenAt, boolean current) {
}