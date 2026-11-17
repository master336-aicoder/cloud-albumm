package com.cloudalbum.ai.face;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class FaceModelDiagnosticsTest {

    @TempDir
    Path tempDir;

    private FaceModelDiagnosticsService service(String dir, boolean enabled, FaceEngineStatus.EngineState state) {
        ModelRegistry registry = new ModelRegistry(dir, enabled);
        FaceEngineStatus engineStatus = new FaceEngineStatus();
        if (state == FaceEngineStatus.EngineState.READY) {
            engineStatus.markReady();
        } else if (state == FaceEngineStatus.EngineState.FAILED) {
            engineStatus.markFailed(new IllegalStateException("invalid model format"));
        }
        return new FaceModelDiagnosticsService(registry, engineStatus);
    }

    @Test
    void directoryMissingReportsDirMissing() {
        FaceModelDiagnosticsService service = service(
                tempDir.resolve("missing").toString(), true, FaceEngineStatus.EngineState.READY);

        assertThat(service.reason()).isEqualTo(FaceDtos.ModelReason.DIR_MISSING);
        assertThat(service.ready()).isFalse();
        assertThat(service.models()).allMatch(model ->
                model.reason() == FaceDtos.ModelReason.DIR_MISSING && !model.available());
    }

    @Test
    void tooSmallFilesReportFileTooSmall() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("small"));
        Files.writeString(dir.resolve("yunet.onnx"), "x".repeat(300));
        Files.writeString(dir.resolve("mobilefacenet.onnx"), "x".repeat(300));
        FaceModelDiagnosticsService service = service(dir.toString(), true, FaceEngineStatus.EngineState.READY);

        assertThat(service.reason()).isEqualTo(FaceDtos.ModelReason.FILE_TOO_SMALL);
        assertThat(service.models()).allMatch(model ->
                model.reason() == FaceDtos.ModelReason.FILE_TOO_SMALL && !model.available());
    }

    @Test
    void readyWhenFilesAndEngineAreReady() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("ready"));
        Files.writeString(dir.resolve("yunet.onnx"), "y".repeat(2048));
        Files.writeString(dir.resolve("mobilefacenet.onnx"), "m".repeat(2048));
        FaceModelDiagnosticsService service = service(dir.toString(), true, FaceEngineStatus.EngineState.READY);

        assertThat(service.reason()).isEqualTo(FaceDtos.ModelReason.OK);
        assertThat(service.ready()).isTrue();
        assertThat(service.models()).allMatch(model -> model.available() && model.reason() == FaceDtos.ModelReason.OK);
    }

    @Test
    void engineNotReadyReportsEngineFailed() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("engine-failed"));
        Files.writeString(dir.resolve("yunet.onnx"), "y".repeat(2048));
        Files.writeString(dir.resolve("mobilefacenet.onnx"), "m".repeat(2048));
        FaceModelDiagnosticsService service = service(dir.toString(), true, FaceEngineStatus.EngineState.FAILED);

        assertThat(service.reason()).isEqualTo(FaceDtos.ModelReason.ENGINE_FAILED);
        assertThat(service.ready()).isFalse();
        assertThat(service.models()).allMatch(model ->
                model.reason() == FaceDtos.ModelReason.ENGINE_FAILED && !model.available());
    }

    @Test
    void disabledTakesPriority() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("disabled"));
        Files.writeString(dir.resolve("yunet.onnx"), "y".repeat(2048));
        Files.writeString(dir.resolve("mobilefacenet.onnx"), "m".repeat(2048));
        FaceModelDiagnosticsService service = service(dir.toString(), false, FaceEngineStatus.EngineState.READY);

        assertThat(service.reason()).isEqualTo(FaceDtos.ModelReason.DISABLED);
        assertThat(service.models()).allMatch(model -> model.reason() == FaceDtos.ModelReason.DISABLED);
    }

    @Test
    void dirAliasAndFileNameAreMasked() {
        FaceModelDiagnosticsService service = service(
                tempDir.resolve("masked").toString(), true, FaceEngineStatus.EngineState.READY);

        assertThat(service.dirAlias()).isEqualTo("<数据根>/models/face");
        assertThat(service.dirAlias()).doesNotContain(":");
        assertThat(service.models()).allMatch(model ->
                model.fileName().endsWith(".onnx") && !model.dirAlias().contains("\\"));
    }
}