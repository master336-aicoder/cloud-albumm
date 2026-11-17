package com.cloudalbum.ai.face;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicReference;

/** 进程内动作互斥：安装 / 重载 / 索引提交。加锁顺序固定：先 guard 再引擎写锁。 */
@Component
public class FaceOperationGuard {

    public enum OperationState {
        NONE, INSTALLING, RELOADING
    }

    private final AtomicReference<OperationState> state = new AtomicReference<>(OperationState.NONE);

    public boolean tryBeginInstall() {
        return state.compareAndSet(OperationState.NONE, OperationState.INSTALLING);
    }

    public boolean tryBeginReload() {
        return state.compareAndSet(OperationState.NONE, OperationState.RELOADING);
    }

    public void end() {
        state.set(OperationState.NONE);
    }

    public OperationState current() {
        return state.get();
    }

    public void assertIndexAllowed() {
        if (state.get() != OperationState.NONE) {
            throw new BizException(ErrorCode.SYS_003, "正在安装/重载人脸模型，请稍后");
        }
    }
}