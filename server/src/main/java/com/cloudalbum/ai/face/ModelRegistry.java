package com.cloudalbum.ai.face;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地模型注册：${APP_DATA_DIR}/models/face/{yunet.onnx, mobilefacenet.onnx}。
 * 缺包时 available=false，所有 AI 人脸入口降级（不阻塞其他功能）。
 * 模型不随仓库分发，由 scripts/fetch-face-models.* 下载并校验。
 */
@Slf4j
@Component
public class ModelRegistry {

    private final Path modelDir;
    private final boolean enabled;

    public ModelRegistry(@Value("${app.ai.face.model-dir:./data/models/face}") String modelDir,
                         @Value("${app.ai.face.enabled:true}") boolean enabled) {
        this.modelDir = Path.of(modelDir).toAbsolutePath().normalize();
        this.enabled = enabled;
        if (!available()) {
            log.info("face models unavailable (dir={}, enabled={}); face features degrade", this.modelDir, enabled);
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public Path detectModel() {
        return modelDir.resolve("yunet.onnx");
    }

    public Path embedModel() {
        return modelDir.resolve("mobilefacenet.onnx");
    }

    public boolean available() {
        return enabled && readableModel(detectModel()) && readableModel(embedModel());
    }

    /** Git LFS 指针等损坏文件（< 1 KB）视为不可用。 */
    private static boolean readableModel(Path path) {
        try {
            return Files.isReadable(path) && Files.size(path) > 1024;
        } catch (Exception e) {
            return false;
        }
    }

    public String version() {
        return "yunet-2023mar+mbf-1.0";
    }

    public Path modelDir() {
        return modelDir;
    }

    public List<ModelInfo> models() {
        List<ModelInfo> items = new ArrayList<>();
        items.add(info("FACE_DETECT", "yunet-2023mar", detectModel(), "MIT"));
        items.add(info("FACE_EMBED", "mbf-1.0", embedModel(), "see manifest"));
        return items;
    }

    private ModelInfo info(String kind, String version, Path path, String license) {
        boolean ok = enabled && Files.isReadable(path);
        long bytes = 0;
        try {
            bytes = ok ? Files.size(path) : 0;
        } catch (Exception ignored) {
            ok = false;
        }
        return new ModelInfo(kind, version, ok, path.toString(), bytes, license);
    }

    public record ModelInfo(String kind, String version, boolean available, String path, long bytes, String license) {
    }
}