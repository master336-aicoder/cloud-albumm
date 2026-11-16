package com.cloudalbum.library.service;

import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.library.api.TimelineItemDto;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 资产列表查询：native SQL 组合筛选，避免为每个组合新增 Repository 方法。
 */
@Service
@RequiredArgsConstructor
public class AssetQueryService {

    @PersistenceContext
    private EntityManager entityManager;

    public PageResult<TimelineItemDto> list(Long userId, Long libraryId, String path, Long albumId,
                                            Long tagId, Long personId, String sort, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(size, 1), 500);
        StringBuilder where = new StringBuilder(" where a.status <> 'DELETED'");
        if (libraryId != null) {
            where.append(" and a.library_id = :libraryId");
        }
        if (path != null && !path.isBlank()) {
            where.append(" and (a.storage_key = :path or a.storage_key like :pathPrefix)");
        }
        if (albumId != null) {
            where.append(" and exists (select 1 from album_asset aa where aa.album_id = :albumId and aa.asset_id = a.id)");
        }
        if (tagId != null) {
            where.append(" and exists (select 1 from asset_tag at where at.tag_id = :tagId and at.asset_id = a.id)");
        }
        if (personId != null) {
            where.append(" and exists (select 1 from person_asset pa where pa.person_id = :personId and pa.asset_id = a.id)");
        }
        String order = switch (sort == null ? "" : sort) {
            case "size_desc" -> " order by a.size_bytes desc, a.id desc";
            case "taken_asc" -> " order by coalesce(a.taken_at, a.created_at) asc, a.id asc";
            default -> " order by coalesce(a.taken_at, a.created_at) desc, a.id desc";
        };

        Query countQuery = entityManager.createNativeQuery("select count(*) from asset a" + where);
        Query listQuery = entityManager.createNativeQuery(
                "select a.id, coalesce(a.taken_at, a.created_at) as taken, a.width, a.height, a.mime "
                        + "from asset a" + where + order);
        bind(countQuery, libraryId, path, albumId, tagId, personId);
        bind(listQuery, libraryId, path, albumId, tagId, personId);
        long total = ((Number) countQuery.getSingleResult()).longValue();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = listQuery
                .setFirstResult((safePage - 1) * safeSize)
                .setMaxResults(safeSize)
                .getResultList();
        List<TimelineItemDto> items = new ArrayList<>(rows.size());
        for (Object[] row : rows) {
            Long id = ((Number) row[0]).longValue();
            Instant takenAt = row[1] instanceof Timestamp timestamp ? timestamp.toInstant() : null;
            Integer width = row[2] instanceof Number number ? number.intValue() : null;
            Integer height = row[3] instanceof Number number ? number.intValue() : null;
            String mime = row[4] == null ? "" : String.valueOf(row[4]);
            String type = mime.startsWith("video/") ? "video" : "image";
            items.add(new TimelineItemDto(id, takenAt, width, height, type,
                    "/api/v1/assets/" + id + "/thumb?size=s", null, false, null));
        }
        return PageResult.of(items, total, safePage, safeSize);
    }

    private void bind(Query query, Long libraryId, String path, Long albumId, Long tagId, Long personId) {
        if (libraryId != null) {
            query.setParameter("libraryId", libraryId);
        }
        if (path != null && !path.isBlank()) {
            String normalized = path.startsWith("/") ? path.substring(1) : path;
            query.setParameter("path", normalized);
            query.setParameter("pathPrefix", normalized + "/%");
        }
        if (albumId != null) {
            query.setParameter("albumId", albumId);
        }
        if (tagId != null) {
            query.setParameter("tagId", tagId);
        }
        if (personId != null) {
            query.setParameter("personId", personId);
        }
    }
}