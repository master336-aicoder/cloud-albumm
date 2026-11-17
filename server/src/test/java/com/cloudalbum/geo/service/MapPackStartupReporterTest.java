package com.cloudalbum.geo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@ExtendWith(OutputCaptureExtension.class)
class MapPackStartupReporterTest {

    @TempDir
    Path tempDir;

    @Test
    void emptyDirectoryLogsSingleWarningAndDoesNotThrow(CapturedOutput output) {
        Path dir = tempDir.resolve("maps");
        MapPackStartupReporter reporter = reporter(dir);

        assertThatCode(reporter::report).doesNotThrowAnyException();

        assertThat(output)
                .contains("map.pack-dir=" + dir.toAbsolutePath().normalize())
                .contains("exists=false")
                .contains("packs=0")
                .contains("未识别到瓦片包");
    }

    @Test
    void reportsParsedPack(CapturedOutput output) throws Exception {
        Path dir = tempDir.resolve("maps");
        Files.createDirectories(dir);
        Files.write(dir.resolve("china.pmtiles"), PMTilesReaderTest.buildMinimalPmtiles());
        MapPackStartupReporter reporter = reporter(dir);

        reporter.report();

        assertThat(output)
                .contains("packs=1")
                .contains("map.pack name=china")
                .contains("installed=true");
    }

    private MapPackStartupReporter reporter(Path dir) {
        MapPackService service = new MapPackService(null);
        ReflectionTestUtils.setField(service, "packDir", dir.toString());
        MapPackStartupReporter reporter = new MapPackStartupReporter(service);
        ReflectionTestUtils.setField(reporter, "packDir", dir.toString());
        return reporter;
    }
}