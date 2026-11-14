package com.cloudalbum.sync.api;

import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Map;

public final class SyncDtos {

    private SyncDtos() {
    }

    public record PushOperation(@NotBlank String opId, @NotBlank String entityType, Long entityId,
                                String op, Map<String, Object> payload, Long rev) {
    }

    public record PushResult(String opId, String status, String code, Long rev, String message) {
    }

    public record PushResponse(int applied, List<PushResult> results) {
    }
}