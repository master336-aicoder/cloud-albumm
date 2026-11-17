package com.cloudalbum.ai.face;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 人脸引擎运行态（无依赖叶子）：由 OnnxFaceEngine / Reloader 写入，诊断服务读取。
 * 只保存分类字符串与时间戳，不保存异常原文与任何路径。
 */
@Component
public class FaceEngineStatus {

    public enum EngineState {
        NOT_ATTEMPTED, RELOADING, READY, FAILED
    }

    public record Snapshot(EngineState state, String failureCategory,
                           Instant lastAttemptAt, Instant lastSucceededAt,
                           String lastReloadResult, String lastReloadCategory, Long lastReloadElapsedMs) {
    }

    private static final Snapshot INITIAL = new Snapshot(
            EngineState.NOT_ATTEMPTED, null, null, null, null, null, null);

    private final AtomicReference<Snapshot> current = new AtomicReference<>(INITIAL);

    public void markReady() {
        Snapshot previous = current.get();
        current.set(new Snapshot(EngineState.READY, null, previous.lastAttemptAt(), Instant.now(),
                previous.lastReloadResult(), previous.lastReloadCategory(), previous.lastReloadElapsedMs()));
    }

    public void markSkipped() {
        current.set(INITIAL);
    }

    public void markFailed(Throwable error) {
        Snapshot previous = current.get();
        current.set(new Snapshot(EngineState.FAILED, classify(error), Instant.now(), previous.lastSucceededAt(),
                previous.lastReloadResult(), previous.lastReloadCategory(), previous.lastReloadElapsedMs()));
    }

    public void markReloading() {
        Snapshot previous = current.get();
        current.set(new Snapshot(EngineState.RELOADING, previous.failureCategory(), previous.lastAttemptAt(),
                previous.lastSucceededAt(), previous.lastReloadResult(), previous.lastReloadCategory(),
                previous.lastReloadElapsedMs()));
    }

    /** 结果只记录动作结论；engineState 取“当前可用会话”（有成功记录即 READY，失败保留旧会话）。 */
    public void markReload(String outcome, String category, Long elapsedMs) {
        Snapshot previous = current.get();
        EngineState state;
        if ("SUCCEEDED".equals(outcome)) {
            state = EngineState.READY;
        } else {
            state = previous.lastSucceededAt() != null ? EngineState.READY : EngineState.FAILED;
        }
        current.set(new Snapshot(state, previous.failureCategory(), Instant.now(), previous.lastSucceededAt(),
                outcome, category, elapsedMs));
    }

    public EngineState state() {
        return current.get().state();
    }

    public Snapshot snapshot() {
        return current.get();
    }

    public String lastFailureCategoryOrNull() {
        return current.get().failureCategory();
    }

    private static String classify(Throwable error) {
        String message = error == null || error.getMessage() == null ? "" : error.getMessage().toLowerCase();
        if (message.contains("protobuf") || message.contains("invalid") || message.contains("model")) {
            return "模型文件格式不合法";
        }
        if (message.contains("native") || message.contains("onnxruntime") || message.contains("library")) {
            return "ONNX 运行库不可用";
        }
        if (message.contains("memory") || message.contains("outofmemory")) {
            return "资源不足";
        }
        return "未知";
    }
}