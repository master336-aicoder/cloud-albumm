package com.cloudalbum.common.util;

/**
 * 解析 HTTP Range 头。非法输入返回 null，由调用方响应 416。
 * 支持单段：bytes=0-1023 / bytes=1024- / bytes=-500；不支持多段。
 */
public record ByteRange(long startInclusive, long endInclusive) {

    public long length() {
        return endInclusive - startInclusive + 1;
    }

    public static ByteRange parse(String header, long fileSize) {
        if (header == null || header.isBlank() || fileSize <= 0) {
            return null;
        }
        String value = header.trim();
        if (!value.startsWith("bytes=") || value.indexOf(',') >= 0) {
            return null;
        }
        String spec = value.substring("bytes=".length()).trim();
        int dash = spec.indexOf('-');
        if (dash < 0 || spec.indexOf('-', dash + 1) >= 0) {
            return null;
        }
        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();
        try {
            long start;
            long end;
            if (startPart.isEmpty()) {
                if (endPart.isEmpty()) {
                    return null;
                }
                long suffix = Long.parseLong(endPart);
                if (suffix <= 0) {
                    return null;
                }
                start = Math.max(0, fileSize - suffix);
                end = fileSize - 1;
            } else {
                start = Long.parseLong(startPart);
                if (start < 0 || start >= fileSize) {
                    return null;
                }
                end = endPart.isEmpty() ? fileSize - 1 : Long.parseLong(endPart);
                if (end < start) {
                    return null;
                }
                end = Math.min(end, fileSize - 1);
            }
            return new ByteRange(start, end);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}