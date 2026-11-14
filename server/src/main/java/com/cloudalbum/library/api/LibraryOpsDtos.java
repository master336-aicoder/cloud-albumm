package com.cloudalbum.library.api;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;

public final class LibraryOpsDtos {

    private LibraryOpsDtos() {
    }

    public record TrashItem(Long id, Instant takenAt, Integer w, Integer h, String type, String th,
                            String fileName, long sizeBytes, Instant deletedAt) {
    }

    public record MissingItem(Long id, Instant takenAt, Integer w, Integer h, String type, String th,
                              String fileName, String lastKnownPath, int missCount) {
    }

    public record AssetIdsRequest(@NotEmpty List<Long> assetIds) {
    }

    public record CleanupRequest(@NotNull Long libraryId, @NotEmpty List<Long> assetIds, @NotNull String action) {
    }

    public record BatchResult(int succeeded, List<Failure> failed) {
        public record Failure(Long assetId, String code) {
        }
    }

    public record MaintainRequest(String kind) {
    }

    public record MaintainResponse(Long taskId, String kind, String status) {
    }
}