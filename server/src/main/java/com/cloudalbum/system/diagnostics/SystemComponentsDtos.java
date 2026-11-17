package com.cloudalbum.system.diagnostics;

import java.util.List;
import java.util.Map;

public final class SystemComponentsDtos {

    private SystemComponentsDtos() {
    }

    public enum ComponentStatus {
        NORMAL, DEGRADED, MISSING, UNKNOWN
    }

    public record ComponentItem(String id, String group, String groupLabel, String name, String status,
                                String summary, Map<String, Object> detail, String hint, long durationMs) {
    }

    public record SystemComponents(List<ComponentItem> components, List<ComponentItem> toolchain,
                                   String checkedAt, String snapshotNote) {
    }
}