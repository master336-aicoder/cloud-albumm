package com.cloudalbum.system.bootstrap;

import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/** 前置路径校验：先判定再落库；非法输入零实体。禁止触碰 web/**。 */
@Component
public class LocalLibraryPathPolicy {

    private static final int MAX_LENGTH = 1024;

    public PathVerdict validate(String raw) {
        if (raw == null || raw.isBlank()) {
            return PathVerdict.fail("MISSING", "SKIPPED_NO_PATH");
        }
        if (raw.length() > MAX_LENGTH) {
            return PathVerdict.fail("TOO_LONG", "ROOT_TOO_LONG");
        }
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                return PathVerdict.fail("INVALID_CHARS", "ROOT_INVALID_CHARS");
            }
        }
        Path path;
        try {
            path = Path.of(raw).toAbsolutePath().normalize();
        } catch (Exception e) {
            return PathVerdict.fail("INVALID_CHARS", "ROOT_INVALID_CHARS");
        }
        if (!Files.exists(path)) {
            return PathVerdict.fail("MISSING", "ROOT_MISSING");
        }
        if (!Files.isDirectory(path)) {
            return PathVerdict.fail("NOT_DIR", "ROOT_NOT_DIRECTORY");
        }
        if (!Files.isReadable(path)) {
            return PathVerdict.fail("UNREADABLE", "ROOT_UNREADABLE");
        }
        try (Stream<Path> probe = Files.list(path)) {
            probe.findFirst();
        } catch (Exception e) {
            return PathVerdict.fail("UNREADABLE", "ROOT_UNREADABLE");
        }
        Path real;
        try {
            real = path.toRealPath();
        } catch (Exception e) {
            return PathVerdict.fail("UNREADABLE", "ROOT_UNREADABLE");
        }
        Path repo = findRepoRoot(real);
        if (repo != null && real.startsWith(repo.resolve("web"))) {
            return PathVerdict.fail("FORBIDDEN", "ROOT_FORBIDDEN");
        }
        return PathVerdict.ok(real);
    }

    private static Path findRepoRoot(Path start) {
        Path current = Files.isDirectory(start) ? start : start.getParent();
        for (int i = 0; i < 4 && current != null; i++) {
            if (Files.isDirectory(current.resolve("web")) && Files.isDirectory(current.resolve("server"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }
}