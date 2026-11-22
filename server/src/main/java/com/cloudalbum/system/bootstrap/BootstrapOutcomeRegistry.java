package com.cloudalbum.system.bootstrap;

import org.springframework.stereotype.Component;

/** 初始化结果快照注册表：只读对外，写入仅同包。 */
@Component
public class BootstrapOutcomeRegistry {

    private volatile BootstrapOutcome current = BootstrapOutcome.initial();

    public BootstrapOutcome current() {
        return current;
    }

    void update(BootstrapOutcome outcome) {
        this.current = outcome;
    }
}