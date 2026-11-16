package com.cloudalbum.geo.service;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.indexing.metadata.GeoExtractor;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 地图片段：重新解析库内资产 EXIF GPS，写入 gps_lat/gps_lon。
 * 本地离线，无网络依赖；单张失败不中断。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeoIndexTaskHandler implements TaskHandler {

    private final AssetRepository assetRepository;
    private final BackendService backendService;
    private final AdapterFactory adapterFactory;
    private final GeoExtractor geoExtractor;

    @Override
    public TaskType type() {
        return TaskType.GEO_INDEX;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        Long libraryId = context.libraryId();
        if (libraryId == null) {
            throw new IllegalStateException("GEO_INDEX requires libraryId");
        }
        List<Asset> assets = assetRepository.findByLibraryIdAndStatus(libraryId, AssetStatus.ACTIVE);
        int done = 0;
        int found = 0;
        for (Asset asset : assets) {
            if (context.isCancelled()) {
                return;
            }
            try {
                var backend = backendService.getEntity(asset.getBackendId());
                try (InputStream in = adapterFactory.get(backend).openRead(asset.getStorageKey(), null)) {
                    GeoExtractor.GeoPoint point = geoExtractor.extract(in);
                    if (point != null) {
                        asset.setGpsLat(BigDecimal.valueOf(point.lat()).setScale(6, RoundingMode.HALF_UP));
                        asset.setGpsLon(BigDecimal.valueOf(point.lon()).setScale(6, RoundingMode.HALF_UP));
                        found++;
                    } else {
                        asset.setGpsLat(null);
                        asset.setGpsLon(null);
                    }
                    assetRepository.save(asset);
                }
            } catch (Exception e) {
                log.debug("geo index failed asset={} reason={}", asset.getId(), e.getMessage());
            }
            done++;
            if (done % 100 == 0) {
                context.progress(-1, done, assets.size());
            }
        }
        context.progress(100, done, assets.size());
        context.log("geo index finished: scanned=" + done + ", withGps=" + found);
    }
}