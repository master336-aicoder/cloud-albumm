package com.cloudalbum.organize.service;

import com.cloudalbum.organize.api.OrgDtos;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 智能相册规则求值：白名单字段 + 参数化 SQL，避免注入。 */
@Service
public class SmartQueryService {

    @PersistenceContext
    private EntityManager entityManager;

    public List<Long> matchingAssetIds(Long libraryId, Map<String, Object> rule, int limit) {
        StringBuilder sql = new StringBuilder("select a.id from asset a where a.library_id = :libraryId "
                + "and a.status = 'ACTIVE'");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("libraryId", libraryId);
        if (rule != null) {
            if (rule.get("camera") != null) {
                sql.append(" and a.camera_model like :camera");
                params.put("camera", "%" + rule.get("camera") + "%");
            }
            if (rule.get("city") != null) {
                sql.append(" and a.gps_city = :city");
                params.put("city", rule.get("city"));
            }
            if (rule.get("from") != null) {
                sql.append(" and a.taken_at >= :from");
                params.put("from", Instant.parse(String.valueOf(rule.get("from"))));
            }
            if (rule.get("to") != null) {
                sql.append(" and a.taken_at < :to");
                params.put("to", Instant.parse(String.valueOf(rule.get("to"))));
            }
            if (rule.get("rating") != null) {
                sql.append(" and coalesce(a.rating, 0) >= :rating");
                params.put("rating", ((Number) rule.get("rating")).intValue());
            }
            if (rule.get("format") != null) {
                sql.append(" and lower(a.file_name) like :format");
                params.put("format", "%." + String.valueOf(rule.get("format")).toLowerCase() + "%");
            }
            if (rule.get("hasGps") instanceof Boolean hasGps) {
                sql.append(hasGps ? " and a.gps_lat is not null" : " and a.gps_lat is null");
            }
            if (rule.get("tagId") != null) {
                sql.append(" and exists (select 1 from asset_tag at where at.asset_id = a.id and at.tag_id = :tagId)");
                params.put("tagId", ((Number) rule.get("tagId")).longValue());
            }
            if (rule.get("personId") != null) {
                sql.append(" and exists (select 1 from person_asset pa where pa.asset_id = a.id and pa.person_id = :personId)");
                params.put("personId", ((Number) rule.get("personId")).longValue());
            }
        }
        sql.append(" order by a.taken_at desc nulls last, a.id desc");
        var query = entityManager.createNativeQuery(sql.toString());
        params.forEach(query::setParameter);
        query.setMaxResults(Math.min(Math.max(limit, 1), 2000));
        List<?> rows = query.getResultList();
        List<Long> ids = new ArrayList<>(rows.size());
        for (Object row : rows) {
            ids.add(((Number) row).longValue());
        }
        return ids;
    }

    public long count(Long libraryId, Map<String, Object> rule) {
        return matchingAssetIds(libraryId, rule, 2000).size();
    }

    public void validate(Map<String, Object> rule) {
        if (rule == null) {
            return;
        }
        var allowed = java.util.Set.of("camera", "city", "tagId", "personId", "from", "to",
                "rating", "format", "hasGps");
        for (String key : rule.keySet()) {
            if (!allowed.contains(key)) {
                throw new com.cloudalbum.common.exception.BizException(
                        com.cloudalbum.common.exception.ErrorCode.ORG_008, "规则字段非法：" + key);
            }
        }
        try {
            if (rule.get("from") != null) {
                Instant.parse(String.valueOf(rule.get("from")));
            }
            if (rule.get("to") != null) {
                Instant.parse(String.valueOf(rule.get("to")));
            }
        } catch (Exception e) {
            throw new com.cloudalbum.common.exception.BizException(
                    com.cloudalbum.common.exception.ErrorCode.ORG_008, "时间格式非法");
        }
    }
}