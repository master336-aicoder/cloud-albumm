package com.cloudalbum.ai.face.install;

import com.cloudalbum.ai.face.FaceAuditPublisher;
import com.cloudalbum.ai.face.FaceModelDiagnosticsService;
import com.cloudalbum.ai.face.FaceOperationGuard;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** 安装提交编排：预检、活动任务判重、guard、随机幂等键。 */
@Service
@RequiredArgsConstructor
public class FaceModelInstaller {

    private final FaceModelSourceCatalog catalog;
    private final FaceOperationGuard guard;
    private final FaceModelInstallRegistry registry;
    private final FaceModelDiagnosticsService diagnostics;
    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;
    private final FaceAuditPublisher audit;
    private final AtomicLong seq = new AtomicLong();

    public FaceModelInstallDtos.InstallAccepted submit(Long actorId, boolean reinstall) {
        if (!catalog.enabled()) {
            throw new BizException(ErrorCode.COM_009, "人脸模型安装未配置来源或锚点");
        }
        List<FaceModelSourceCatalog.SourceSpec> sources = catalog.sources();
        if (sources.isEmpty()) {
            throw new BizException(ErrorCode.COM_009, "人脸模型安装来源为空");
        }
        FaceModelSourceCatalog.SourceSpec spec = sources.get(0);
        synchronized (this) {
            Long active = registry.activeTaskId();
            if (active != null) {
                return new FaceModelInstallDtos.InstallAccepted(active, "RUNNING", true);
            }
            if (diagnostics.ready() && !reinstall) {
                throw new BizException(ErrorCode.COM_002, "模型已安装；如需重装请确认");
            }
            if (!guard.tryBeginInstall()) {
                throw new BizException(ErrorCode.SYS_003, "正在安装/重载人脸模型，请稍后");
            }
            String key = "face-model-install:" + seq.incrementAndGet();
            TaskSubmitter.TaskRef ref = taskSubmitterProvider.getObject().submit(TaskSpec.of(
                    TaskType.FACE_MODEL_INSTALL, null, null,
                    Map.of("sourceId", spec.id(), "reinstall", reinstall), key, actorId));
            registry.begin(ref.taskId());
            audit.installSubmit(actorId, ref.taskId(), spec.id());
            return new FaceModelInstallDtos.InstallAccepted(ref.taskId(), ref.status(), false);
        }
    }

    public void cancel(Long taskId) {
        taskSubmitterProvider.getObject().cancelTask(taskId, TaskType.FACE_MODEL_INSTALL);
    }

    public FaceModelInstallDtos.InstallTaskView status(Long taskId) {
        FaceModelInstallRegistry.InstallSnapshot snapshot = registry.view(taskId);
        if (snapshot == null) {
            throw new BizException(ErrorCode.COM_005, "安装任务不存在");
        }
        List<FaceModelInstallDtos.InstallFileResult> files = snapshot.files().stream()
                .map(file -> new FaceModelInstallDtos.InstallFileResult(file.fileName(), file.result(), file.bytes()))
                .toList();
        return new FaceModelInstallDtos.InstallTaskView(snapshot.taskId(), snapshot.status(), snapshot.stage(),
                snapshot.progress(), snapshot.doneBytes(), snapshot.totalBytes(), files,
                snapshot.reloadResult(), snapshot.failureCategory(), snapshot.cancelled(), null, null);
    }
}