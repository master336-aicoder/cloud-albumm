package com.cloudalbum.search.service;

import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.api.TimelineItemDto;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.service.TimelineService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SearchService {

    private final TimelineService timelineService;

    @PersistenceContext
    private EntityManager entityManager;

    private final Cache<String, Map<String, List<String>>> suggestCache = Caffeine.newBuilder()
            .maximumSize(500).expireAfterWrite(Duration.ofMinutes(5)).build();

    public PageResult<TimelineItemDto> search(SearchSpec spec) {
        if (spec.viewerId() == null) {
            throw new BizException(ErrorCode.SRH_006);
        }
        long offset = (long) (spec.page() - 1) * spec.size();
        if (offset > 1000) {
            throw new BizException(ErrorCode.SRH_005);
        }
        Map<String, Object> params = new LinkedHashMap<>();
        String where = where(spec, params);
        String order = switch (spec.sort()) {
            case "taken_asc" -> " order by a.taken_at asc nulls last, a.id asc";
            case "size_desc" -> " order by a.size_bytes desc, a.id desc";
            default -> " order by a.taken_at desc nulls last, a.id desc";
        };
        String sql = "select a.* from asset a where " + where + order;
        var query = entityManager.createNativeQuery(sql, Asset.class);
        params.forEach(query::setParameter);
        query.setFirstResult((int) offset);
        query.setMaxResults(spec.size());
        @SuppressWarnings("unchecked")
        List<Asset> assets = query.getResultList();

        String countSql = "select count(*) from asset a where " + where;
        var countQuery = entityManager.createNativeQuery(countSql);
        params.forEach(countQuery::setParameter);
        long total = ((Number) countQuery.getSingleResult()).longValue();

        List<TimelineItemDto> items = assets.stream().map(timelineService::toItem).toList();
        boolean hasMore = offset + items.size() < total;
        return new PageResult<>(items, total, spec.page(), spec.size(), hasMore);
    }

    public Map<String, List<String>> suggest(String q) {
        String keyword = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        return suggestCache.get(keyword, this::aggregate);
    }

    private Map<String, List<String>> aggregate(String keyword) {
        String like = "%" + keyword + "%";
        List<String> cameras = stringList(entityManager.createNativeQuery(
                        "select distinct camera_model from asset where camera_model is not null "
                                + "and lower(camera_model) like :q order by camera_model")
                .setParameter("q", like).setMaxResults(5).getResultList());
        List<String> cities = stringList(entityManager.createNativeQuery(
                        "select distinct gps_city from asset where gps_city is not null "
                                + "and lower(gps_city) like :q order by gps_city")
                .setParameter("q", like).setMaxResults(5).getResultList());
        List<String> tags = stringList(entityManager.createNativeQuery(
                        "select distinct name from tag where lower(name) like :q order by name")
                .setParameter("q", like).setMaxResults(5).getResultList());
        List<String> people = stringList(entityManager.createNativeQuery(
                        "select distinct name from person where name is not null and lower(name) like :q order by name")
                .setParameter("q", like).setMaxResults(5).getResultList());
        Map<String, List<String>> result = new LinkedHashMap<>();
        result.put("cameras", cameras);
        result.put("cities", cities);
        result.put("tags", tags);
        result.put("people", people);
        return result;
    }

    private List<String> stringList(List<?> rows) {
        List<String> values = new ArrayList<>();
        for (Object row : rows) {
            values.add(String.valueOf(row));
        }
        return values;
    }

    private String where(SearchSpec spec, Map<String, Object> params) {
        StringBuilder where = new StringBuilder("a.status = :status");
        params.put("status", AssetStatus.ACTIVE.name());
        if (!spec.libraryIds().isEmpty()) {
            where.append(" and a.library_id in :libraries");
            params.put("libraries", spec.libraryIds());
        }
        if (spec.q() != null && !spec.q().isBlank()) {
            where.append(" and (lower(a.file_name) like :keyword or lower(coalesce(a.description,'')) like :keyword "
                    + "or lower(coalesce(a.camera_model,'')) like :keyword or lower(coalesce(a.lens,'')) like :keyword "
                    + "or lower(coalesce(a.gps_city,'')) like :keyword)");
            params.put("keyword", "%" + spec.q().toLowerCase(Locale.ROOT) + "%");
        }
        if (spec.camera() != null) {
            where.append(" and lower(a.camera_model) = :camera");
            params.put("camera", spec.camera().toLowerCase(Locale.ROOT));
        }
        if (spec.lens() != null) {
            where.append(" and lower(coalesce(a.lens,'')) like :lens");
            params.put("lens", "%" + spec.lens().toLowerCase(Locale.ROOT) + "%");
        }
        if (spec.city() != null) {
            where.append(" and a.gps_city = :city");
            params.put("city", spec.city());
        }
        if (spec.country() != null) {
            where.append(" and a.gps_country = :country");
            params.put("country", spec.country());
        }
        if (spec.from() != null) {
            where.append(" and a.taken_at >= :from");
            params.put("from", spec.from());
        }
        if (spec.to() != null) {
            where.append(" and a.taken_at < :to");
            params.put("to", spec.to());
        }
        if (spec.type() != null) {
            switch (spec.type()) {
                case "video" -> where.append(" and a.is_video = true");
                case "image" -> where.append(" and a.is_video = false");
                case "live" -> where.append(" and a.is_animated = true");
                default -> { }
            }
        }
        if (spec.ratingMin() != null) {
            where.append(" and coalesce(a.rating, 0) >= :rating");
            params.put("rating", spec.ratingMin());
        }
        if (spec.tagIds() != null) {
            int index = 0;
            for (Long tagId : spec.tagIds()) {
                String name = "tag" + index++;
                where.append(" and exists (select 1 from asset_tag at where at.asset_id = a.id and at.tag_id = :")
                        .append(name).append(")");
                params.put(name, tagId);
            }
        }
        if (spec.personId() != null) {
            where.append(" and exists (select 1 from person_asset pa where pa.asset_id = a.id and pa.person_id = :personId)");
            params.put("personId", spec.personId());
        }
        if (spec.favorite()) {
            where.append(" and exists (select 1 from user_asset_state uas where uas.asset_id = a.id "
                    + "and uas.user_id = :viewerId and uas.favorite = true)");
            params.put("viewerId", spec.viewerId());
        }
        return where.toString();
    }
}