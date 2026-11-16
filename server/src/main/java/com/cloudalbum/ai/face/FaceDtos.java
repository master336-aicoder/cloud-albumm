package com.cloudalbum.ai.face;

import java.util.List;

public final class FaceDtos {

    private FaceDtos() {
    }

    public record FaceItem(Long id, Long assetId, double x, double y, double w, double h,
                           double score, Long personId, String personName, String modelVersion,
                           boolean needsReview) {
    }

    public record FaceIndexRequest(Long libraryId, List<Long> assetIds) {
    }

    public record FaceClusterRequest(Long libraryId, Double threshold, Boolean full) {
    }

    public record SplitRequest(List<Long> faceIds) {
    }

    public record TaskResponse(Long taskId, String status) {
    }
}