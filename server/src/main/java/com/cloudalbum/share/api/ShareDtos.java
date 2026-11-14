package com.cloudalbum.share.api;

import jakarta.validation.constraints.NotBlank;

import java.time.Instant;
import java.util.List;

public final class ShareDtos {

    private ShareDtos() {
    }

    public record CreateShareRequest(@NotBlank String scope, Long targetId, String password, Integer ttlDays,
                                     Integer maxViews, Boolean allowDownload, Boolean allowOriginal,
                                     Boolean hideGps, Boolean watermark, String title, List<Long> assetIds) {
    }

    public record UpdateShareRequest(String status, Integer ttlDays, Boolean allowDownload,
                                     Boolean allowOriginal, Boolean watermark, String password) {
    }

    public record ShareItem(Long id, String token, String url, String scope, String title, String status,
                            Instant expiresAt, int viewCount, boolean allowDownload, boolean allowOriginal,
                            boolean watermark, Instant createdAt, Instant lastAccessAt) {
    }

    public record ShareMeta(String title, String scope, long itemCount, boolean requiresPassword,
                            boolean allowDownload, boolean allowOriginal, boolean watermark, String ownerName) {
    }

    public record UnlockRequest(@NotBlank String password) {
    }

    public record UnlockResponse(String shareSession, long expiresIn) {
    }

    public record AccessItem(Long id, String action, String ip, String userAgent, Instant occurredAt) {
    }

    public record CollectionUploadRequest(String backendId, @NotBlank String fileName,
                                          Long sizeBytes, String sha256, String mime, String targetPath) {
    }

    public record CollectionUploadResponse(boolean instant, String uploadId, Long assetId) {
    }
}