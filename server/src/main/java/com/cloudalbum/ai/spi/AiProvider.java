package com.cloudalbum.ai.spi;

/**
 * 智能分析端口：V2.0 接本地模型（人脸/CLIP/OCR），当前由 Noop 实现。
 */
public interface AiProvider {

    String name();

    boolean available();

    AiResult analyze(String storageKey);

    record AiResult(boolean ok, String label, double confidence, String detail) {
    }
}