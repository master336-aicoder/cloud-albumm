package com.cloudalbum.storage.adapter.support;

import com.cloudalbum.storage.spi.StorageErrorCode;
import com.cloudalbum.storage.spi.StorageException;

/**
 * 远端路径工具：统一 POSIX 相对路径，拒绝越界与非法字符。
 */
public final class RemotePath {

    private RemotePath() {
    }

    /** 规范化为不带前导/尾随斜杠的相对路径；空路径代表根。 */
    public static String normalize(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String unified = path.replace('\\', '/');
        for (int i = 0; i < unified.length(); i++) {
            char c = unified.charAt(i);
            if (c < 0x20) {
                throw new StorageException(StorageErrorCode.PATH_INVALID, false, "路径包含控制字符");
            }
        }
        java.util.Deque<String> parts = new java.util.ArrayDeque<>();
        for (String segment : unified.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                throw new StorageException(StorageErrorCode.PATH_INVALID, false, "路径不允许包含 ..");
            }
            parts.addLast(segment);
        }
        return String.join("/", parts);
    }

    /** 组合绝对路径（以 / 开头），base 可为 null。 */
    public static String absolute(String base, String relative) {
        String normalizedBase = normalize(base);
        String normalizedRelative = normalize(relative);
        String joined = normalizedBase.isEmpty()
                ? normalizedRelative
                : normalizedRelative.isEmpty() ? normalizedBase : normalizedBase + "/" + normalizedRelative;
        return "/" + joined;
    }

    /** 组合相对路径（不带前导斜杠）。 */
    public static String relative(String base, String relative) {
        String joined = absolute(base, relative);
        return joined.substring(1);
    }

    public static String name(String path) {
        String normalized = normalize(path);
        int index = normalized.lastIndexOf('/');
        return index < 0 ? normalized : normalized.substring(index + 1);
    }

    public static String parent(String path) {
        String normalized = normalize(path);
        int index = normalized.lastIndexOf('/');
        return index < 0 ? "" : normalized.substring(0, index);
    }

    /** URI 路径编码：逐段编码，保留斜杠。 */
    public static String encodePath(String absolutePath) {
        String[] segments = absolutePath.split("/", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                sb.append('/');
            }
            sb.append(java.net.URLEncoder.encode(segments[i], java.nio.charset.StandardCharsets.UTF_8)
                    .replace("+", "%20"));
        }
        return sb.toString();
    }
}