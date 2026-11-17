package com.cloudalbum.ai.face.install;

/** 来源展示脱敏：只输出来源 ID，禁止回显 URL / 查询串 / 凭据片段。 */
public final class SourceIdOnly {

    private SourceIdOnly() {
    }

    public static String display(String sourceId) {
        if (sourceId == null || sourceId.isBlank()) {
            return "configured";
        }
        return sourceId.replaceAll("[^A-Za-z0-9_-]", "");
    }
}