package com.cloudalbum.imp.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;

public final class UploadDtos {

    private UploadDtos() {
    }

    public record CreateUploadRequest(@NotNull Long libraryId, @NotNull Long backendId,
                                      @NotBlank String fileName, @NotNull Long sizeBytes,
                                      String sha256, String mime, String targetPath) {
    }

    public record CreateUploadResponse(boolean instant, String uploadId, int chunkSize, int chunks,
                                       Instant expiresAt, Long assetId) {
    }

    public record ResumeResponse(String uploadId, List<Integer> received, List<Integer> missing,
                                 int chunkSize, Instant expiresAt) {
    }

    public record CompleteRequest(String sha256) {
    }

    public record CompleteResponse(Long assetId, Long taskId) {
    }

    public record UploadStatus(String uploadId, String fileName, long sizeBytes, List<Integer> received,
                               double progress, String status, Instant expiresAt) {
    }

    public record IngestRequest(@NotNull Long libraryId, @NotNull Long backendId, List<String> paths, String mode) {
    }

    public record IngestResponse(int accepted, int skipped, Long taskId, List<String> rejected) {
    }
}