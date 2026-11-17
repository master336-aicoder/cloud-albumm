package com.cloudalbum.ai.face;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

class OnnxFaceEngineReloadTest {

    @TempDir
    Path tempDir;

    private ModelRegistry registry(boolean withFiles) {
        Path dir = tempDir.resolve("models-" + System.nanoTime());
        if (withFiles) {
            try {
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("yunet.onnx"), "y".repeat(2048));
                Files.writeString(dir.resolve("mobilefacenet.onnx"), "m".repeat(2048));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return new ModelRegistry(dir.toString(), true);
    }

    private static final class FakeSessions {
        final AtomicInteger closed = new AtomicInteger();
        final OrtSession detect = mock(OrtSession.class);
        final OrtSession embed = mock(OrtSession.class);

        FakeSessions() {
            try {
                doAnswer(invocation -> {
                    closed.incrementAndGet();
                    return null;
                }).when(detect).close();
                doAnswer(invocation -> {
                    closed.incrementAndGet();
                    return null;
                }).when(embed).close();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        FaceSessionFactory factory() {
            return registry -> new FaceSessionFactory.Sessions(OrtEnvironment.getEnvironment(), detect, embed);
        }
    }

    @Test
    void reloadReplacesSessionAndClosesOldOne() throws Exception {
        OnnxFaceEngine engine = new OnnxFaceEngine(registry(true), new FaceEngineStatus());
        FakeSessions first = new FakeSessions();
        engine.useSessionFactory(first.factory());
        engine.reload();
        assertThat(engine.available()).isTrue();

        FakeSessions second = new FakeSessions();
        engine.useSessionFactory(second.factory());
        engine.reload();

        assertThat(engine.available()).isTrue();
        assertThat(first.closed.get()).isEqualTo(2);
        assertThat(second.closed.get()).isZero();
    }

    @Test
    void reloadFailureKeepsOldSession() throws Exception {
        OnnxFaceEngine engine = new OnnxFaceEngine(registry(true), new FaceEngineStatus());
        FakeSessions first = new FakeSessions();
        engine.useSessionFactory(first.factory());
        engine.reload();

        engine.useSessionFactory(registry -> {
            throw new IllegalStateException("invalid model");
        });

        assertThatThrownBy(engine::reload).isInstanceOf(IllegalStateException.class);
        assertThat(engine.available()).isTrue();
        assertThat(first.closed.get()).isZero();
    }

    @Test
    void detachClosesSession() throws Exception {
        OnnxFaceEngine engine = new OnnxFaceEngine(registry(true), new FaceEngineStatus());
        FakeSessions fake = new FakeSessions();
        engine.useSessionFactory(fake.factory());
        engine.reload();

        engine.detachForInstall();

        assertThat(engine.available()).isFalse();
        assertThat(fake.closed.get()).isEqualTo(2);
    }

    @Test
    void initWithoutModelsMarksSkipped() {
        FaceEngineStatus status = new FaceEngineStatus();
        OnnxFaceEngine engine = new OnnxFaceEngine(registry(false), status);

        engine.init();

        assertThat(engine.available()).isFalse();
        assertThat(status.state()).isEqualTo(FaceEngineStatus.EngineState.NOT_ATTEMPTED);
    }
}