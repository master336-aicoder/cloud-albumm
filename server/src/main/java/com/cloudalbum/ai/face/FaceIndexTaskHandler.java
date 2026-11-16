package com.cloudalbum.ai.face;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.indexing.metadata.MediaInspector;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.organize.domain.Face;
import com.cloudalbum.organize.repository.FaceRepository;
import com.cloudalbum.organize.service.PersonService;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 人脸索引：读取原图 → YuNet 检测 → 5 点对齐 → MobileFaceNet 512-d → face 表。
 * 已存在 face 的资产跳过（幂等）；模型缺失由上层拦截。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FaceIndexTaskHandler implements TaskHandler {

    private final AssetRepository assetRepository;
    private final FaceRepository faceRepository;
    private final BackendService backendService;
    private final AdapterFactory adapterFactory;
    private final OnnxFaceEngine engine;
    private final MediaInspector mediaInspector;
    private final PersonService personService;

    @Override
    public TaskType type() {
        return TaskType.FACE_INDEX;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        Long libraryId = context.libraryId();
        if (libraryId == null) {
            throw new IllegalStateException("FACE_INDEX requires libraryId");
        }
        List<Asset> assets = resolveAssets(libraryId, context);
        int done = 0;
        int detected = 0;
        for (Asset asset : assets) {
            if (context.isCancelled()) {
                return;
            }
            if (!faceRepository.findByAssetIdOrderByIdAsc(asset.getId()).isEmpty()) {
                done++;
                continue;
            }
            try {
                detected += indexAsset(asset);
            } catch (Exception e) {
                log.debug("face index failed asset={} reason={}", asset.getId(), e.getMessage());
            }
            done++;
            if (done % 20 == 0) {
                context.progress(-1, done, assets.size());
            }
        }
        context.progress(100, done, assets.size());
        personService.syncLibrary(libraryId);
        context.log("face index finished: assets=" + done + ", faces=" + detected);
    }

    private List<Asset> resolveAssets(Long libraryId, TaskContext context) {
        Object raw = context.payload().get("assetIds");
        if (raw instanceof List<?> ids && !ids.isEmpty()) {
            List<Asset> items = new ArrayList<>();
            for (Object id : ids) {
                if (id instanceof Number number) {
                    assetRepository.findById(number.longValue())
                            .filter(asset -> asset.getStatus() == AssetStatus.ACTIVE)
                            .ifPresent(items::add);
                }
            }
            return items;
        }
        return assetRepository.findByLibraryIdAndStatus(libraryId, AssetStatus.ACTIVE);
    }

    private int indexAsset(Asset asset) throws Exception {
        var backend = backendService.getEntity(asset.getBackendId());
        BufferedImage image;
        try (InputStream in = adapterFactory.get(backend).openRead(asset.getStorageKey(), null)) {
            image = OnnxFaceEngine.readImage(in);
        }
        if (image == null) {
            return 0;
        }
        List<OnnxFaceEngine.Detection> detections = engine.detect(image);
        int saved = 0;
        for (OnnxFaceEngine.Detection detection : detections) {
            float shortSide = Math.min(detection.w(), detection.h());
            if (shortSide < 64) {
                continue;
            }
            BufferedImage aligned = engine.align(image, detection.landmarks());
            byte[] embedding = engine.embed(aligned);
            if (embedding == null) {
                continue;
            }
            Face face = new Face();
            face.setLibraryId(asset.getLibraryId());
            face.setAssetId(asset.getId());
            face.setBboxX(Math.round(detection.x()));
            face.setBboxY(Math.round(detection.y()));
            face.setBboxW(Math.round(detection.w()));
            face.setBboxH(Math.round(detection.h()));
            face.setScore(BigDecimal.valueOf(detection.score()).setScale(4, RoundingMode.HALF_UP));
            face.setQuality(BigDecimal.valueOf(shortSide).setScale(2, RoundingMode.HALF_UP));
            face.setEmbedding(embedding);
            face.setModelVersion(engine.version());
            faceRepository.save(face);
            saved++;
        }
        return saved;
    }
}