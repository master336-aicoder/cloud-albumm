package com.cloudalbum.ai.service;

import com.cloudalbum.ai.spi.AiProvider;
import org.springframework.stereotype.Component;

@Component
public class NoopAiProvider implements AiProvider {

    @Override
    public String name() {
        return "noop";
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public AiResult analyze(String storageKey) {
        return new AiResult(false, null, 0, "AI provider not configured (V2.0)");
    }
}