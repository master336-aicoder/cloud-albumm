package com.cloudalbum.common.util;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 路径安全守卫：拒绝绝对路径、..、控制字符、Windows 保留名，并校验未逃逸根目录。
 * 所有外部路径（storage_key、目录浏览、分享路径）必须先经过本类。
 */
public final class PathGuard {

    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x1F\\x7F]");
    private static final int MAX_PATH_LENGTH = 4096;

    private final Path root;

    public PathGuard(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    /**
     * 将相对路径解析为根目录下的绝对路径；非法或越界抛 IllegalArgumentException。
     */
    public Path resolve(String relative) {
        if (relative == null || relative.isBlank()) {
            return root;
        }
        String normalized = normalize(relative);
        Path candidate = root.resolve(normalized).normalize();
        if (!candidate.startsWith(root)) {
            throw new IllegalArgumentException("path escapes root: " + relative);
        }
        if (candidate.equals(root)) {
            return root;
        }
        // 已存在的路径再用 realPath 校验，防止软链接逃逸。
        try {
            Path real = candidate.toRealPath();
            if (!real.startsWith(root.toRealPath())) {
                throw new IllegalArgumentException("symlink escapes root: " + relative);
            }
            return real;
        } catch (java.nio.file.NoSuchFileException e) {
            return candidate;
        } catch (java.io.IOException e) {
            return candidate;
        }
    }

    /**
     * 校验并归一化相对路径（POSIX 风格，无前后斜杠）。
     */
    public static String normalize(String relative) {
        if (relative == null) {
            throw new IllegalArgumentException("path is null");
        }
        if (relative.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("path too long");
        }
        if (CONTROL.matcher(relative).find()) {
            throw new IllegalArgumentException("path contains control characters");
        }
        if (relative.indexOf('\\') >= 0) {
            throw new IllegalArgumentException("backslash is not allowed");
        }
        String value = relative.replace('\\', '/').trim();
        if (value.startsWith("/") || value.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("absolute path is not allowed");
        }
        while (value.startsWith("./")) {
            value = value.substring(2);
        }
        if (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (value.isEmpty()) {
            return "";
        }
        String[] segments = value.split("/");
        StringBuilder sb = new StringBuilder();
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                throw new IllegalArgumentException("parent traversal is not allowed");
            }
            String upper = segment.toUpperCase(Locale.ROOT);
            int dot = upper.indexOf('.');
            String baseName = dot > 0 ? upper.substring(0, dot) : upper;
            if (WINDOWS_RESERVED.contains(baseName)) {
                throw new IllegalArgumentException("reserved file name: " + segment);
            }
            if (!sb.isEmpty()) {
                sb.append('/');
            }
            sb.append(segment);
        }
        return sb.toString();
    }
}