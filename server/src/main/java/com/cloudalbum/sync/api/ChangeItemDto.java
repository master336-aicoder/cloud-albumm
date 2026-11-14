package com.cloudalbum.sync.api;

import java.time.Instant;
import java.util.Map;

public record ChangeItemDto(Long seq, String type, Long id, String op, Instant at, Map<String, Object> payload) {
}