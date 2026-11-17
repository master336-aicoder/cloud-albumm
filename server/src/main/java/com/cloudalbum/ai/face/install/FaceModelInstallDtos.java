package com.cloudalbum.ai.face.install;

import java.util.List;

public final class FaceModelInstallDtos {

    private FaceModelInstallDtos() {
    }

    public record InstallAccepted(Long taskId, String status, boolean existing) {
    }

    public record ReloadAccepted(String status, String startedAt) {
    }

    public record InstallFileResult(String fileName, String result, long bytes) {
    }

    public record InstallTaskView(Long taskId, String status, String stage, Integer progress,
                                  Long doneBytes, Long totalBytes, List<InstallFileResult> files,
                                  String reloadResult, String failureCategory, boolean cancelled,
                                  String createdAt, String finishedAt) {
    }

    public record VerifyFileView(String fileName, boolean present, long bytes, String result) {
    }

    public record VerifyResult(String verdict, List<VerifyFileView> files) {
    }
}