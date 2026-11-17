package com.cloudalbum.ai.face;

import java.util.List;

public final class FaceDtos {

    private FaceDtos() {
    }

    /** 模型不可用原因，按优先级由诊断服务唯一给出。 */
    public enum ModelReason {
        OK, DISABLED, DIR_MISSING, FILE_MISSING, FILE_TOO_SMALL, UNREADABLE, ENGINE_FAILED
    }

    public record ModelStatus(String kind, String version, boolean available, ModelReason reason,
                              String fileName, String dirAlias, long bytes, String license,
                              String engineState, String failureCategory, String lastAttemptAt,
                              String lastSucceededAt, String lastReloadResult, String lastReloadCategory,
                              Long lastReloadElapsedMs) {
    }

    public record FaceItem(Long id, Long assetId, double x, double y, double w, double h,
                           double score, Long personId, String personName, String modelVersion,
                           boolean needsReview) {
    }

    public record FaceIndexRequest(Long libraryId, List<Long> assetIds) {
    }

    public record FaceClusterRequest(Long libraryId, Double threshold, Boolean full, Boolean force) {
    }

    public record SplitRequest(List<Long> faceIds) {
    }

    public record TaskResponse(Long taskId, String status, Boolean existing) {
    }
}