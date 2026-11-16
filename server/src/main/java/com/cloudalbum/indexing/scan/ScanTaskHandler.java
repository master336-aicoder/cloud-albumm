package com.cloudalbum.indexing.scan;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.event.AssetIndexedEvent;
import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.common.util.HashUtil;
import com.cloudalbum.indexing.metadata.GeoExtractor;
import com.cloudalbum.indexing.metadata.MediaInspector;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.domain.ExifStatus;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.domain.LibraryBackend;
import com.cloudalbum.library.domain.ScanState;
import com.cloudalbum.library.domain.VariantStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.LibraryBackendRepository;
import com.cloudalbum.library.service.LibraryService;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageEntry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 扫描任务：DISCOVER → CLASSIFY → INDEX → MISSING → RECONCILE。
 * 逐条提交事务，避免长事务；进度与取消通过 TaskContext 回调。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScanTaskHandler implements TaskHandler {

    private final LibraryBackendRepository libraryBackendRepository;
    private final BackendService backendService;
    private final AdapterFactory adapterFactory;
    private final AssetRepository assetRepository;
    private final com.cloudalbum.library.repository.AssetPathRepository assetPathRepository;
    private final LibraryService libraryService;
    private final MediaInspector mediaInspector;
    private final GeoExtractor geoExtractor;
    private final AppProperties props;
    private final ApplicationEventPublisher events;

    @Override
    public TaskType type() {
        return TaskType.SCAN;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        if (context.libraryId() == null) {
            throw new IllegalStateException("SCAN requires libraryId");
        }
        Library library = libraryService.getEntity(context.libraryId());
        List<LibraryBackend> mounts = libraryBackendRepository.findByLibraryIdAndEnabledTrue(library.getId());
        if (mounts.isEmpty()) {
            libraryService.updateScanState(library.getId(), ScanState.IDLE, null, null);
            return;
        }

        Set<String> seen = new HashSet<>();
        long processed = 0;
        long added = 0;
        try {
            for (LibraryBackend mount : mounts) {
                StorageBackend backend = backendService.getEntity(mount.getBackendId());
                StorageAdapter adapter = adapterFactory.get(backend);
                long[] result = walk(adapter, backend, library, mount, "", 0, seen, context, processed);
                processed = result[0];
                added += result[1];
                context.progress(-1, processed, 0);
            }

            List<Asset> existing = new java.util.ArrayList<>();
            existing.addAll(assetRepository.findByLibraryIdAndStatus(library.getId(), AssetStatus.ACTIVE));
            existing.addAll(assetRepository.findByLibraryIdAndStatus(library.getId(), AssetStatus.MISSING));
            for (Asset asset : existing) {
                if (!seen.contains(asset.getBackendId() + "|" + asset.getStorageKey())) {
                    asset.markMissing();
                    if (asset.confirmDeleted()) {
                        events.publishEvent(AssetIndexedEvent.delete(asset.getId(), asset.getLibraryId(),
                                asset.getBackendId(), Instant.now()));
                    }
                    assetRepository.save(asset);
                }
            }

            long count = assetRepository.countByLibraryIdAndStatus(library.getId(), AssetStatus.ACTIVE);
            long bytes = assetRepository.sumSizeBytes(library.getId(), AssetStatus.ACTIVE);
            libraryService.updateScanState(library.getId(), ScanState.IDLE, count, bytes);
            context.progress(100, processed, processed);
            context.log("scan finished: processed=" + processed + ", added=" + added + ", active=" + count);
        } catch (Exception e) {
            libraryService.updateScanState(library.getId(), ScanState.ERROR, null, null);
            throw e;
        }
    }

    private long[] walk(StorageAdapter adapter, StorageBackend backend, Library library, LibraryBackend mount,
                        String path, int depth, Set<String> seen, TaskContext context, long processed) {
        if (depth > 64 || context.isCancelled()) {
            return new long[]{processed, 0};
        }
        long added = 0;
        String afterKey = null;
        while (true) {
            List<StorageEntry> entries = adapter.list(path, new ListOptions(500, afterKey, false));
            if (entries.isEmpty()) {
                break;
            }
            for (StorageEntry entry : entries) {
                if (context.isCancelled()) {
                    return new long[]{processed, added};
                }
                if (entry.directory()) {
                    if (mount.isIncludeSubdir()) {
                        long[] child = walk(adapter, backend, library, mount, entry.path(), depth + 1, seen, context, processed);
                        processed = child[0];
                        added += child[1];
                    }
                    continue;
                }
                processed++;
                if (indexFile(adapter, backend, library, entry, seen)) {
                    added++;
                }
                if (processed % 20 == 0) {
                    context.progress(-1, processed, 0);
                }
            }
            afterKey = entries.get(entries.size() - 1).name();
            if (entries.size() < 500) {
                break;
            }
        }
        return new long[]{processed, added};
    }

    private boolean indexFile(StorageAdapter adapter, StorageBackend backend, Library library,
                              StorageEntry entry, Set<String> seen) {
        if (!mediaInspector.isAllowed(entry.name())) {
            return false;
        }
        if (entry.size() > props.getLibrary().getMaxFileBytes()) {
            return false;
        }
        String key = entry.path();
        seen.add(backend.getId() + "|" + key);

        Asset asset = assetRepository.findByBackendIdAndStorageKey(backend.getId(), key).orElse(null);
        boolean unchanged = asset != null
                && asset.getSizeBytes() == entry.size()
                && entry.lastModified() != null
                && entry.lastModified().equals(asset.getSourceMtime())
                && asset.getStatus() == AssetStatus.ACTIVE;
        if (unchanged) {
            upsertPath(asset, backend, entry, asset.getContentHash());
            return false;
        }

        String hash = null;
        try (InputStream in = adapter.openRead(key, null)) {
            hash = HashUtil.sha256(in);
        } catch (Exception e) {
            log.debug("hash failed backend={} key={} reason={}", backend.getId(), key, e.getMessage());
        }

        // 移动识别：同后端同哈希不同路径视为移动，保留资产 ID 仅更新 storage_key。
        if (asset == null && hash != null) {
            for (Asset candidate : assetRepository.findByBackendIdAndContentHashAndStatus(
                    backend.getId(), hash, AssetStatus.ACTIVE)) {
                if (!candidate.getStorageKey().equals(key)
                        && !seen.contains(backend.getId() + "|" + candidate.getStorageKey())) {
                    seen.add(backend.getId() + "|" + candidate.getStorageKey());
                    asset = candidate;
                    assetPathRepository.findByBackendIdAndStorageKey(backend.getId(), candidate.getStorageKey())
                            .ifPresent(assetPathRepository::delete);
                    break;
                }
            }
        }
        if (asset == null) {
            asset = new Asset();
            asset.setLibraryId(library.getId());
            asset.setBackendId(backend.getId());
        }

        MediaInspector.ImageMeta meta = MediaInspector.ImageMeta.unavailable();
        if (!mediaInspector.isVideo(entry.name())) {
            try (InputStream in = adapter.openRead(key, null)) {
                meta = mediaInspector.inspect(in);
            } catch (Exception e) {
                log.debug("image inspect failed key={} reason={}", key, e.getMessage());
            }
        }

        asset.setStorageKey(key);
        asset.setFileName(entry.name());
        asset.setMime(mediaInspector.mime(entry.name()));
        asset.setSizeBytes(entry.size());
        asset.setSourceMtime(entry.lastModified());
        asset.setSourceEtag(entry.etag());
        asset.setContentHash(hash);
        asset.setPhash(meta.phash());
        asset.setWidth(meta.width());
        asset.setHeight(meta.height());
        asset.setVideo(mediaInspector.isVideo(entry.name()));
        if (asset.getTakenAt() == null) {
            asset.setTakenAt(entry.lastModified() == null ? Instant.now() : entry.lastModified());
            asset.setTimeInferred(true);
        }
        asset.setExifStatus(meta.decoded() ? ExifStatus.NONE : ExifStatus.FAILED);
        try (InputStream gpsStream = adapter.openRead(key, null)) {
            GeoExtractor.GeoPoint point = geoExtractor.extract(gpsStream);
            if (point != null) {
                asset.setGpsLat(java.math.BigDecimal.valueOf(point.lat())
                        .setScale(6, java.math.RoundingMode.HALF_UP));
                asset.setGpsLon(java.math.BigDecimal.valueOf(point.lon())
                        .setScale(6, java.math.RoundingMode.HALF_UP));
            }
        } catch (Exception e) {
            log.debug("gps extract failed key={} reason={}", key, e.getMessage());
        }
        asset.setVariantStatus(VariantStatus.PENDING);
        asset.setStatus(AssetStatus.ACTIVE);
        asset.setMissCount(0);
        asset.setDeletedAt(null);
        asset = assetRepository.save(asset);

        // 多副本合并：MERGE 模式下同库同哈希仅保留主记录。
        if ("MERGE".equalsIgnoreCase(library.getDedupMode()) && hash != null) {
            Long currentId = asset.getId();
            Asset primary = assetRepository
                    .findByLibraryIdAndContentHashAndStatus(library.getId(), hash, AssetStatus.ACTIVE)
                    .stream().filter(a -> !a.getId().equals(currentId) && a.isPrimary()).findFirst().orElse(null);
            if (primary != null) {
                asset.setPrimary(false);
                asset.setDuplicateOf(primary.getId());
                asset = assetRepository.save(asset);
            } else if (!asset.isPrimary()) {
                asset.setPrimary(true);
                asset.setDuplicateOf(null);
                asset = assetRepository.save(asset);
            }
        }
        upsertPath(asset, backend, entry, hash);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fileName", asset.getFileName());
        payload.put("mime", asset.getMime());
        payload.put("sizeBytes", asset.getSizeBytes());
        if (asset.getTakenAt() != null) {
            payload.put("takenAt", asset.getTakenAt().toString());
        }
        events.publishEvent(AssetIndexedEvent.upsert(asset.getId(), asset.getLibraryId(), asset.getBackendId(),
                Instant.now(), payload));
        return true;
    }

    private void upsertPath(Asset asset, StorageBackend backend, StorageEntry entry, String hash) {
        if (asset.getId() == null) {
            return;
        }
        var path = assetPathRepository.findByBackendIdAndStorageKey(backend.getId(), entry.path())
                .orElseGet(com.cloudalbum.library.domain.AssetPath::new);
        path.setAssetId(asset.getId());
        path.setBackendId(backend.getId());
        path.setStorageKey(entry.path());
        path.setRole(asset.isPrimary() ? "PRIMARY" : "REPLICA");
        path.setSizeBytes(entry.size());
        path.setMtime(entry.lastModified());
        path.setContentHash(hash);
        assetPathRepository.save(path);
    }
}