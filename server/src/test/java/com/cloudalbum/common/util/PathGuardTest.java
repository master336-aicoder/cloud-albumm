package com.cloudalbum.common.util;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PathGuardTest {

    private final PathGuard guard = new PathGuard(Path.of(System.getProperty("java.io.tmpdir")));

    @Test
    void rejectsParentTraversal() {
        assertThatThrownBy(() -> guard.resolve("../../etc/passwd"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAbsolutePath() {
        assertThatThrownBy(() -> guard.resolve("C:/Windows/system32"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizesWindowsStyleButRejectsBackslash() {
        assertThat(PathGuard.normalize("2024/日本/")).isEqualTo("2024/日本");
        assertThatThrownBy(() -> PathGuard.normalize("2024\\日本"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resolvesInsideRoot() {
        assertThat(guard.resolve("a/b.jpg").toString()).contains("a");
    }

    @Test
    void rejectsReservedName() {
        assertThatThrownBy(() -> PathGuard.normalize("CON.txt"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}