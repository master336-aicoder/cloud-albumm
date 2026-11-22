package com.cloudalbum.system.bootstrap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class LocalLibraryPathPolicyTest {

    @TempDir
    Path tempDir;

    private final LocalLibraryPathPolicy policy = new LocalLibraryPathPolicy();

    @Test
    void blankIsSkipped() {
        assertThat(policy.validate("   ").reasonCode()).isEqualTo("SKIPPED_NO_PATH");
        assertThat(policy.validate(null).state()).isEqualTo("MISSING");
    }

    @Test
    void tooLongIsRejected() {
        assertThat(policy.validate("a".repeat(1025)).state()).isEqualTo("TOO_LONG");
    }

    @Test
    void controlCharsAreRejected() {
        assertThat(policy.validate("C:\\tmp\u0001bad").state()).isEqualTo("INVALID_CHARS");
    }

    @Test
    void missingIsRejected() {
        PathVerdict verdict = policy.validate(tempDir.resolve("nope").toString());
        assertThat(verdict.state()).isEqualTo("MISSING");
        assertThat(verdict.reasonCode()).isEqualTo("ROOT_MISSING");
    }

    @Test
    void fileIsRejected() throws Exception {
        Path file = Files.writeString(tempDir.resolve("file.txt"), "x");
        assertThat(policy.validate(file.toString()).state()).isEqualTo("NOT_DIR");
    }

    @Test
    void relativePathIsResolvedAgainstCwd() throws Exception {
        PathVerdict verdict = policy.validate(".");

        assertThat(verdict.ok()).isTrue();
        assertThat(verdict.normalized().isAbsolute()).isTrue();
        assertThat(verdict.normalized()).isEqualTo(Path.of(".").toAbsolutePath().normalize().toRealPath());
    }

    @Test
    void trailingSeparatorIsAccepted() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("ok-trailing"));
        PathVerdict verdict = policy.validate(dir.toString() + java.io.File.separator);

        assertThat(verdict.ok()).isTrue();
        assertThat(verdict.normalized()).isEqualTo(dir.toRealPath());
    }

    @Test
    void dotSegmentsAreNormalized() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("ok-dot"));
        PathVerdict verdict = policy.validate(dir.resolve(".").resolve("sub").resolve("..").toString());

        assertThat(verdict.ok()).isTrue();
        assertThat(verdict.normalized()).isEqualTo(dir.toRealPath());
    }

    @Test
    void driveLetterCaseDoesNotMatter() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("ok-case"));
        String path = dir.toRealPath().toString();
        assumeTrue(path.length() > 2 && path.charAt(1) == ':');
        String lower = path.substring(0, 1).toLowerCase() + path.substring(1);
        PathVerdict verdict = policy.validate(lower);

        assertThat(verdict.ok()).isTrue();
        assertThat(verdict.normalized()).isEqualTo(dir.toRealPath());
    }

    @Test
    void webTreeIsForbidden() {
        Path web = Path.of("..").toAbsolutePath().normalize().resolve("web");
        assumeTrue(Files.isDirectory(web));
        assertThat(policy.validate(web.toString()).state()).isEqualTo("FORBIDDEN");
    }
}