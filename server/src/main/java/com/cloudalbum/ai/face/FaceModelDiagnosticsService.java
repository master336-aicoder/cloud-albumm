package com.cloudalbum.ai.face;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/** 人脸模型诊断唯一组装点：文件事实 + 引擎状态。 */
@Service
@RequiredArgsConstructor
public class FaceModelDiagnosticsService {

    private final ModelRegistry registry;
    private final FaceEngineStatus engineStatus;

    public List<FaceDtos.ModelStatus> models() {
        return List.of(status(ModelRegistry.ModelKind.FACE_DETECT), status(ModelRegistry.ModelKind.FACE_EMBED));
    }

    private FaceDtos.ModelStatus status(ModelRegistry.ModelKind kind) {
        ModelRegistry.ModelFileFacts facts = registry.fileFacts(kind);
        FaceDtos.ModelReason reason = facts.reason();
        boolean ready = facts.ok() && engineStatus.state() == FaceEngineStatus.EngineState.READY;
        if (facts.ok() && engineStatus.state() != FaceEngineStatus.EngineState.READY) {
            reason = FaceDtos.ModelReason.ENGINE_FAILED;
        }
        FaceEngineStatus.Snapshot snapshot = engineStatus.snapshot();
        return new FaceDtos.ModelStatus(kind.name(), kind.version(), ready, reason,
                facts.fileName(), registry.dirAlias(), facts.sizeBytes(), kind.license(),
                snapshot.state().name(), snapshot.failureCategory(),
                snapshot.lastAttemptAt() == null ? null : snapshot.lastAttemptAt().toString(),
                snapshot.lastSucceededAt() == null ? null : snapshot.lastSucceededAt().toString(),
                snapshot.lastReloadResult(), snapshot.lastReloadCategory(), snapshot.lastReloadElapsedMs());
    }

    public boolean filesReady() {
        return registry.available();
    }

    public FaceEngineStatus.Snapshot engineSnapshot() {
        return engineStatus.snapshot();
    }

    public boolean ready() {
        return registry.available() && engineStatus.state() == FaceEngineStatus.EngineState.READY;
    }

    public FaceDtos.ModelReason reason() {
        if (!registry.enabled()) {
            return FaceDtos.ModelReason.DISABLED;
        }
        FaceDtos.ModelReason detect = registry.fileFacts(ModelRegistry.ModelKind.FACE_DETECT).reason();
        FaceDtos.ModelReason embed = registry.fileFacts(ModelRegistry.ModelKind.FACE_EMBED).reason();
        if (detect != FaceDtos.ModelReason.OK) {
            return detect;
        }
        if (embed != FaceDtos.ModelReason.OK) {
            return embed;
        }
        if (engineStatus.state() != FaceEngineStatus.EngineState.READY) {
            return FaceDtos.ModelReason.ENGINE_FAILED;
        }
        return FaceDtos.ModelReason.OK;
    }

    public String dirAlias() {
        return registry.dirAlias();
    }

    public FaceEngineStatus.EngineState engineState() {
        return engineStatus.state();
    }
}