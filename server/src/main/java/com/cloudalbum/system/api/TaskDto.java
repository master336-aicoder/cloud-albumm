package com.cloudalbum.system.api;

import java.time.Instant;

public record TaskDto(Long id, String type, String status, int progress, long totalUnits, long doneUnits,
                      int attempt, String lastError, Long libraryId, Long backendId,
                      Instant createdAt, Instant startedAt, Instant finishedAt) {
}