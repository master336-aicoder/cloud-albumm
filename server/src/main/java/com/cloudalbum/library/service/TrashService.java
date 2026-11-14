package com.cloudalbum.library.service;

import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.event.AssetIndexedEvent;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.api.LibraryOpsDtos;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetPathRepository;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.AssetVariantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TrashService {

    private final AssetRepository assetRepository;
    private final AssetPathRepository assetPathRepository;
    private final AssetVariantRepository variantRepository;
    private final ApplicationEventPublisher events;
    private final LibraryAccessGuard accessGuard;

    public PageResult<LibraryOpsDtos.TrashItem> trash(Long libraryId, int page, int size) {
        int pageNumber = Math.max(1, page);
        int pageSize = Math.min(Math.max(1, size), 100);
        var result = assetRepository.findTrash(libraryId, AssetStatus.DELETED,
                org.springframework.data.domain.PageRequest.of(pageNumber - 1, pageSize));
        List<LibraryOpsDtos.TrashItem> items = result.getContent().stream()
                .map(a -> new LibraryOpsDtos.TrashItem(a.getId(), a.getTakenAt(), a.getWidth(), a.getHeight(),
                        a.isVideo() ? "video" : "image", thumb(a), a.getFileName(), a.getSizeBytes(), a.getDeletedAt()))
                .toList();
        return new PageResult<>(items, result.getTotalElements(), pageNumber, pageSize, result.hasNext());
    }

    @Transactional
    public int restore(List<Long> assetIds, Long actorId) {
        int count = 0;
        for (Long id : assetIds) {
            Asset asset = assetRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.LIB_003));
            accessGuard.assertLibrary(actorId, asset.getLibraryId(), "DELETE");
            if (asset.getStatus() != AssetStatus.DELETED) {
                throw new BizException(ErrorCode.LIB_004);
            }
            asset.setStatus(AssetStatus.ACTIVE);
            asset.setDeletedAt(null);
            asset.setMissCount(0);
            assetRepository.save(asset);
            events.publishEvent(AssetIndexedEvent.upsert(asset.getId(), asset.getLibraryId(), asset.getBackendId(),
                    Instant.now(), java.util.Map.of("fileName", asset.getFileName())));
            count++;
        }
        events.publishEvent(AuditEvent.of(actorId, "TRASH_RESTORE", "ASSET", null));
        return count;
    }

    /** 物理清除仅作用于索引与派生件，原件不动。 */
    @Transactional
    public int purge(List<Long> assetIds, Long actorId) {
        int count = 0;
        for (Long id : assetIds) {
            Asset asset = assetRepository.findById(id).orElse(null);
            if (asset == null) {
                continue;
            }
            accessGuard.assertLibrary(actorId, asset.getLibraryId(), "MANAGE");
            if (asset.getStatus() != AssetStatus.DELETED) {
                throw new BizException(ErrorCode.LIB_004, "仅回收站中的资产可彻底删除");
            }
            variantRepository.findByAssetIdAndSizeCode(asset.getId(),
                            com.cloudalbum.library.domain.SizeCode.M)
                    .ifPresent(v -> deleteQuietly(Path.of(v.getRelPath())));
            assetPathRepository.deleteByAssetId(id);
            assetRepository.delete(asset);
            events.publishEvent(AssetIndexedEvent.delete(asset.getId(), asset.getLibraryId(), asset.getBackendId(),
                    Instant.now()));
            count++;
        }
        events.publishEvent(AuditEvent.of(actorId, "TRASH_PURGE", "ASSET", null));
        return count;
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
            // 派生物清理失败由 GC 任务兜底
        }
    }

    private String thumb(Asset asset) {
        String version = asset.getContentHash() == null ? "v" + asset.getVersion()
                : com.cloudalbum.common.util.HashUtil.short8(asset.getContentHash());
        return "/api/v1/assets/" + asset.getId() + "/thumb?size=s&v=" + version;
    }
}