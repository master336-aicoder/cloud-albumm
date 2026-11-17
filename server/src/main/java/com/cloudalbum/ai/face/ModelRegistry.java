package com.cloudalbum.ai.face;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 本地模型注册：${APP_DATA_DIR}/models/face/{yunet.onnx, mobilefacenet.onnx}。
 * 缺包时 available=false，所有 AI 人脸入口降级（不阻塞其他功能）。
 * 本类只描述“文件事实”，不依赖 OnnxFaceEngine / FaceEngineStatus。
 */
@Slf4j
@Component
public class ModelRegistry {

    public enum ModelKind {
        FACE_DETECT("yunet.onnx", "yunet-2023mar", "MIT"),
        FACE_EMBED("mobilefacenet.onnx", "mbf-1.0", "see manifest");

        private final String fileName;
        private final String version;
        private final String license;

        ModelKind(String fileName, String version, String license) {
            this.fileName = fileName;
            this.version = version;
            this.license = license;
        }

        public String fileName() {
            return fileName;
        }

        public String version() {
            return version;
        }

        public String license() {
            return license;
        }
    }

    public record ModelFileFacts(ModelKind kind, String fileName, boolean exists, boolean readable,
                                 long sizeBytes, FaceDtos.ModelReason reason) {
        public boolean ok() {
            return reason == FaceDtos.ModelReason.OK;
        }
    }

    private final Path modelDir;
    private final boolean enabled;

    public ModelRegistry(@Value("${app.ai.face.model-dir:./data/models/face}") String modelDir,
                         @Value("${app.ai.face.enabled:true}") boolean enabled) {
        this.modelDir = Path.of(modelDir).toAbsolutePath().normalize();
        this.enabled = enabled;
        if (!available()) {
            log.info("face models unavailable (enabled={}); face features degrade", enabled);
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public Path detectModel() {
        return modelDir.resolve(ModelKind.FACE_DETECT.fileName());
    }

    public Path embedModel() {
        return modelDir.resolve(ModelKind.FACE_EMBED.fileName());
    }

    public boolean available() {
        return enabled
                && fileFacts(ModelKind.FACE_DETECT).ok()
                && fileFacts(ModelKind.FACE_EMBED).ok();
    }

    /**
     * 文件级事实与唯一原因。判定顺序：DISABLED > DIR_MISSING > FILE_MISSING > UNREADABLE > FILE_TOO_SMALL > OK。
     */
    public ModelFileFacts fileFacts(ModelKind kind) {
        Path path = modelDir.resolve(kind.fileName());
        boolean dirExists = Files.isDirectory(modelDir);
        boolean exists = Files.exists(path);
        boolean readable = exists && Files.isReadable(path);
        long sizeBytes = 0;
        if (exists) {
            try {
                sizeBytes = Files.size(path);
            } catch (Exception e) {
                readable = false;
            }
        }
        FaceDtos.ModelReason reason;
        if (!enabled) {
            reason = FaceDtos.ModelReason.DISABLED;
        } else if (!dirExists) {
            reason = FaceDtos.ModelReason.DIR_MISSING;
        } else if (!exists) {
            reason = FaceDtos.ModelReason.FILE_MISSING;
        } else if (!readable) {
            reason = FaceDtos.ModelReason.UNREADABLE;
        } else if (sizeBytes <= 1024) {
            reason = FaceDtos.ModelReason.FILE_TOO_SMALL;
        } else {
            reason = FaceDtos.ModelReason.OK;
        }
        return new ModelFileFacts(kind, kind.fileName(), exists, readable, sizeBytes, reason);
    }

    /** 对外展示用目录别名，不暴露绝对路径。 */
    public String dirAlias() {
        return "<数据根>/models/face";
    }

    public String version() {
        return "yunet-2023mar+mbf-1.0";
    }

    public Path modelDir() {
        return modelDir;
    }
}