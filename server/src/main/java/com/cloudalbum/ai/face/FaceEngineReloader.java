package com.cloudalbum.ai.face;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/** 引擎热重载：进程内互斥、30s 上限、失败保留旧会话、结果可观测。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FaceEngineReloader {

    public enum Trigger {
        MANUAL, INSTALL
    }

    public record ReloadResult(boolean success, long elapsedMs) {
    }

    private final OnnxFaceEngine engine;
    private final FaceOperationGuard guard;
    private final FaceEngineStatus status;
    private final FaceModelDiagnosticsService diagnostics;
    private final FaceAuditPublisher audit;
    private final AppProperties props;

    public ReloadResult reload(Trigger trigger, Long actorId) {
        boolean ownsGuard = trigger != Trigger.INSTALL;
        if (ownsGuard && !guard.tryBeginReload()) {
            throw new BizException(ErrorCode.SYS_003, "正在安装/重载人脸模型，请稍后");
        }
        long start = System.currentTimeMillis();
        try {
            if (!diagnostics.filesReady()) {
                throw new BizException(ErrorCode.COM_006, "请先安装人脸模型（<数据根>/models/face）后再重载");
            }
            status.markReloading();
            try {
                CompletableFuture.runAsync(() -> {
                    try {
                        engine.reload();
                    } catch (Exception e) {
                        throw new CompletionException(e);
                    }
                }).orTimeout(props.getAi().getFace().getReload().getTimeoutMs(), TimeUnit.MILLISECONDS).join();
            } catch (Exception e) {
                long elapsed = System.currentTimeMillis() - start;
                status.markReload("FAILED", "LOAD_FAILED", elapsed);
                audit.reload(actorId, "FAILED", elapsed);
                log.warn("face.reload action=failed trigger={} category=LOAD_FAILED elapsedMs={} pid={}",
                        trigger, elapsed, ProcessHandle.current().pid());
                return new ReloadResult(false, elapsed);
            }
            long elapsed = System.currentTimeMillis() - start;
            status.markReload("SUCCEEDED", null, elapsed);
            audit.reload(actorId, "SUCCEEDED", elapsed);
            log.info("face.reload action=succeeded trigger={} elapsedMs={} pid={}",
                    trigger, elapsed, ProcessHandle.current().pid());
            return new ReloadResult(true, elapsed);
        } finally {
            if (ownsGuard) {
                guard.end();
            }
        }
    }
}