package com.cloudalbum.system.bootstrap;

import java.nio.file.Path;

/** 路径判定结果：state ∈ OK/MISSING/NOT_DIR/UNREADABLE/FORBIDDEN/INVALID_CHARS/TOO_LONG。 */
public record PathVerdict(String state, Path normalized, String reasonCode) {

    public boolean ok() {
        return "OK".equals(state);
    }

    public static PathVerdict ok(Path normalized) {
        return new PathVerdict("OK", normalized, null);
    }

    public static PathVerdict fail(String state, String reasonCode) {
        return new PathVerdict(state, null, reasonCode);
    }
}