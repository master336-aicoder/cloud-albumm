package com.cloudalbum.geo.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 地图聚合查询：只取最小投影（id/lat/lon），聚合与 geohash 在服务层完成，
 * 避免 H2/PostgreSQL 的 SQL 方言差异。
 */
@Repository
@RequiredArgsConstructor
public class GeoQueryRepository {

    private static final int DEFAULT_SCAN_LIMIT = 20_000;

    private final JdbcTemplate jdbcTemplate;

    public record GeoPointRow(long id, double lat, double lon) {
    }

    public List<GeoPointRow> findPoints(long libraryId, double minLat, double maxLat,
                                        double minLon, double maxLon, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, DEFAULT_SCAN_LIMIT));
        return jdbcTemplate.query(
                "select id, gps_lat, gps_lon from asset "
                        + "where library_id = ? and status = 'ACTIVE' "
                        + "and gps_lat is not null and gps_lon is not null "
                        + "and gps_lat between ? and ? and gps_lon between ? and ? "
                        + "order by id limit ?",
                (rs, rowNum) -> new GeoPointRow(rs.getLong(1), rs.getDouble(2), rs.getDouble(3)),
                libraryId, minLat, maxLat, minLon, maxLon, safeLimit);
    }

    public List<Long> findIdsByCell(long libraryId, double minLat, double maxLat,
                                    double minLon, double maxLon, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, DEFAULT_SCAN_LIMIT));
        return jdbcTemplate.query(
                "select id from asset where library_id = ? and status = 'ACTIVE' "
                        + "and gps_lat is not null and gps_lon is not null "
                        + "and gps_lat between ? and ? and gps_lon between ? and ? order by id limit ?",
                (rs, rowNum) -> rs.getLong(1),
                libraryId, minLat, maxLat, minLon, maxLon, safeLimit);
    }
}