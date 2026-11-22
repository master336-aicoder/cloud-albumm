package com.cloudalbum.system.bootstrap;

import java.util.List;
import java.util.Map;

/** 启动初始化结果快照：可被日志/单测观察，不暴露真实路径。 */
public record BootstrapOutcome(String state, String reasonCode, String rootAlias, String rootState,
                               Long backendId, Long libraryId, Long albumId,
                               Map<String, Long> entityCounts, ScanInfo scan,
                               List<String> compensationFailed, long elapsedMs) {

    public record ScanInfo(boolean submitted, Long taskId, String skippedReason) {
    }

    public static BootstrapOutcome initial() {
        return new BootstrapOutcome("SKIPPED", "NOT_RUN", LibraryRootAlias.ALIAS, "UNKNOWN",
                null, null, null, Map.of(), new ScanInfo(false, null, "not-run"), List.of(), 0);
    }
}