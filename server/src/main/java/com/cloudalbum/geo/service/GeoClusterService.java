package com.cloudalbum.geo.service;

import com.cloudalbum.common.util.GeoHash;
import com.cloudalbum.geo.api.GeoDtos;
import com.cloudalbum.geo.repository.GeoQueryRepository;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 地图聚合：geohash 网格 + Caffeine 缓存；无瓦片包时前端降级为网格视图。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GeoClusterService {

    private final GeoQueryRepository geoQueryRepository;

    private final Cache<String, List<GeoDtos.ClusterCell>> cache = Caffeine.newBuilder()
            .maximumSize(500)
            .expireAfterWrite(Duration.ofSeconds(60))
            .build();

    @Value("${app.map.pack-dir:./data/maps}")
    private String packDir;

    public List<GeoDtos.ClusterCell> clusters(long libraryId, int zoom, double[] bbox, int limit) {
        String key = libraryId + ":" + zoom + ":" + bboxKey(bbox) + ":" + limit;
        return cache.get(key, ignored -> computeClusters(libraryId, zoom, bbox, limit));
    }

    private List<GeoDtos.ClusterCell> computeClusters(long libraryId, int zoom, double[] bbox, int limit) {
        int precision = GeoHash.precisionForZoom(zoom);
        List<GeoQueryRepository.GeoPointRow> points = geoQueryRepository.findPoints(
                libraryId, bbox[1], bbox[3], bbox[0], bbox[2], Math.min(limit * 40, 20_000));
        Map<String, Agg> groups = new LinkedHashMap<>();
        for (GeoQueryRepository.GeoPointRow point : points) {
            String cell = GeoHash.encode(point.lat(), point.lon(), precision);
            groups.computeIfAbsent(cell, c -> new Agg(c)).add(point);
        }
        return groups.values().stream()
                .map(Agg::toCell)
                .sorted((a, b) -> Integer.compare(b.count(), a.count()))
                .limit(limit)
                .toList();
    }

    public List<GeoDtos.MapAsset> assets(long libraryId, String cell, int limit) {
        double[] bounds = GeoHash.decodeBounds(cell);
        List<Long> ids = geoQueryRepository.findIdsByCell(
                libraryId, bounds[0], bounds[2], bounds[1], bounds[3], limit);
        List<GeoDtos.MapAsset> items = new ArrayList<>();
        for (Long id : ids) {
            items.add(new GeoDtos.MapAsset(id, 0, 0, "/api/v1/assets/" + id + "/thumb?size=s"));
        }
        return items;
    }

    public List<GeoDtos.MapPack> packs() {
        Path dir = Path.of(packDir);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var stream = Files.list(dir)) {
            return stream
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".pmtiles"))
                    .map(path -> new GeoDtos.MapPack(
                            stripExtension(path.getFileName().toString()),
                            "unknown",
                            true,
                            "© OpenStreetMap contributors",
                            path.toAbsolutePath().toString()))
                    .toList();
        } catch (Exception e) {
            log.warn("map packs scan failed: {}", e.getMessage());
            return List.of();
        }
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String bboxKey(double[] bbox) {
        return String.format("%.3f,%.3f,%.3f,%.3f", bbox[0], bbox[1], bbox[2], bbox[3]);
    }

    private static final class Agg {
        private final String cell;
        private double latSum;
        private double lonSum;
        private int count;
        private long coverId = Long.MAX_VALUE;

        private Agg(String cell) {
            this.cell = cell;
        }

        private void add(GeoQueryRepository.GeoPointRow point) {
            latSum += point.lat();
            lonSum += point.lon();
            count++;
            if (point.id() < coverId) {
                coverId = point.id();
            }
        }

        private GeoDtos.ClusterCell toCell() {
            return new GeoDtos.ClusterCell(cell, latSum / count, lonSum / count, count, coverId, null);
        }
    }
}