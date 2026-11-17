package com.cloudalbum.geo.service;

import com.cloudalbum.geo.api.GeoDtos;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** 启动自检：只读输出瓦片包扫描目录与识别结果，便于定位目录配置漂移。 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.map.offline", havingValue = "true", matchIfMissing = true)
public class MapPackStartupReporter {

    private final MapPackService mapPackService;

    @Value("${app.map.pack-dir:./data/maps}")
    private String packDir;

    @EventListener(ApplicationReadyEvent.class)
    public void report() {
        boolean exists = Files.isDirectory(Path.of(packDir).toAbsolutePath().normalize());
        Path dir = mapPackService.dir();
        List<GeoDtos.MapPack> packs;
        try {
            packs = mapPackService.list();
        } catch (Exception e) {
            log.warn("map.pack-dir={} exists={} scan failed: {}", dir, exists, e.getMessage());
            return;
        }
        log.info("map.pack-dir={} exists={} packs={}", dir, exists, packs.size());
        for (GeoDtos.MapPack pack : packs) {
            log.info("map.pack name={} tileType={} z={}-{} installed={} size={}",
                    pack.name(), pack.tileType(), pack.minZoom(), pack.maxZoom(), pack.installed(), pack.sizeBytes());
        }
        if (packs.isEmpty()) {
            log.warn("map.pack 未识别到瓦片包，降级为内置中国国界底图（无地名）；"
                    + "如需地名请执行 scripts/fetch-china-pmtiles.ps1 或设置 MAP_PACK_DIR");
        }
    }
}