package com.cloudalbum.library.service;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.AssetVariantRepository;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import com.cloudalbum.storage.spi.StorageAdapter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * 三类维护任务：
 * REINDEX 清索引后重建（再入队 SCAN）；REBUILD_THUMBS 删派生件并重排；VERIFY_HASH 重算校验。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MaintenanceTaskHandler implements TaskHandler {

    private final AssetRepository assetRepository;
    private final AssetVariantRepository variantRepository;
    private final AdapterFactory adapterFactory;
    private final BackendService backendService;
    private final org.springframework.beans.factory.ObjectProvider<TaskSubmitter> taskSubmitterProvider;

    @Override
    public TaskType type() {
        return TaskType.REINDEX;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        Long libraryId = context.libraryId();
        String kind = String.valueOf(context.payload().getOrDefault("kind", "REINDEX"));
        if ("REBUILD_THUMBS".equals(kind)) {
            rebuildThumbs(context, libraryId);
            return;
        }
        List<Asset> assets = assetRepository.findByLibraryIdAndStatus(libraryId, AssetStatus.ACTIVE);
        if ("VERIFY_HASH".equals(kind)) {
            verify(context, assets);
            return;
        }
        // REINDEX：清空索引（相册/标签按 hash 重挂在扫描阶段完成），再触发全量扫描。
        for (Asset asset : assets) {
            assetRepository.delete(asset);
        }
        taskSubmitterProvider.getObject().submit(TaskSpec.of(TaskType.SCAN, libraryId, null,
                Map.of("mode", "FULL"), "reindex-scan:" + libraryId + ":" + System.currentTimeMillis(),
                context.taskId()));
        context.progress(100, assets.size(), assets.size());
        context.log("reindex cleared " + assets.size() + " assets");
    }

    private void rebuildThumbs(TaskContext context, Long libraryId) throws Exception {
        List<Asset> assets = assetRepository.findByLibraryIdAndStatus(libraryId, AssetStatus.ACTIVE);
        long done = 0;
        for (Asset asset : assets) {
            if (context.isCancelled()) {
                return;
            }
            variantRepository.findByAssetIdAndSizeCode(asset.getId(), com.cloudalbum.library.domain.SizeCode.S)
                    .ifPresent(v -> deleteFile(v.getRelPath()));
            variantRepository.findByAssetIdAndSizeCode(asset.getId(), com.cloudalbum.library.domain.SizeCode.M)
                    .ifPresent(v -> deleteFile(v.getRelPath()));
            variantRepository.findByAssetIdAndSizeCode(asset.getId(), com.cloudalbum.library.domain.SizeCode.L)
                    .ifPresent(v -> deleteFile(v.getRelPath()));
            variantRepository.deleteAll(variantRepository.findAll().stream()
                    .filter(v -> v.getAssetId().equals(asset.getId())).toList());
            asset.setVariantStatus(com.cloudalbum.library.domain.VariantStatus.PENDING);
            assetRepository.save(asset);
            taskSubmitterProvider.getObject().submit(TaskSpec.of(TaskType.THUMBNAIL, libraryId, asset.getBackendId(),
                    Map.of("assetId", asset.getId()), "thumb:" + asset.getId(), context.taskId()));
            done++;
            context.progress((int) (done * 100 / Math.max(assets.size(), 1)), done, assets.size());
        }
    }

    private void verify(TaskContext context, List<Asset> assets) throws Exception {
        long done = 0;
        long tampered = 0;
        for (Asset asset : assets) {
            if (context.isCancelled()) {
                return;
            }
            try {
                StorageAdapter adapter = adapterFactory.get(backendService.getEntity(asset.getBackendId()));
                String hash;
                try (InputStream in = adapter.openRead(asset.getStorageKey(), null)) {
                    hash = com.cloudalbum.common.util.HashUtil.sha256(in);
                }
                boolean same = hash != null && hash.equalsIgnoreCase(asset.getContentHash());
                asset.setIntegrityStatus(same ? "OK" : "TAMPERED");
                if (!same) {
                    tampered++;
                }
                assetRepository.save(asset);
            } catch (Exception e) {
                log.debug("verify failed asset={} reason={}", asset.getId(), e.getMessage());
            }
            done++;
            context.progress((int) (done * 100 / Math.max(assets.size(), 1)), done, assets.size());
        }
        context.log("hash verified: total=" + assets.size() + ", tampered=" + tampered);
    }

    private void deleteFile(String relPath) {
        try {
            java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(relPath));
        } catch (Exception ignored) {
            // 忽略清理失败
        }
    }
}