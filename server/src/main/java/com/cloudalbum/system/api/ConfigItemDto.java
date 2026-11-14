package com.cloudalbum.system.api;

import java.time.Instant;

public record ConfigItemDto(String key, String value, Instant updatedAt) {
}