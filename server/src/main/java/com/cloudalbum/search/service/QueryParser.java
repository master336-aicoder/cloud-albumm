package com.cloudalbum.search.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 查询语法解析：自由词 + ext:/camera:/lens:/city:/person:/rating: + 日期片段。 */
public final class QueryParser {

    private QueryParser() {
    }

    public static SearchSpec parse(String q, Long libraryId, String libraryIdsRaw, String fromRaw,
                                   String toRaw, String camera, String lens, String city, String country,
                                   List<Long> tagIds, Long personId, String type, Boolean fav,
                                   String sort, Long viewerId, int page, int size) {
        List<Long> libraries = new ArrayList<>();
        if (libraryId != null) {
            libraries.add(libraryId);
        }
        if (libraryIdsRaw != null && !libraryIdsRaw.isBlank()) {
            for (String raw : libraryIdsRaw.split(",")) {
                if (!raw.isBlank()) {
                    libraries.add(Long.parseLong(raw.trim()));
                }
            }
        }
        Instant from = parseInstant(fromRaw, "from");
        Instant to = parseInstant(toRaw, "to");
        if (from != null && to != null && !from.isBefore(to)) {
            throw new BizException(ErrorCode.SRH_002);
        }

        String freeText = q == null ? "" : q.trim();
        if (freeText.length() > 100) {
            throw new BizException(ErrorCode.SRH_001);
        }
        String cameraValue = camera;
        String lensValue = lens;
        String cityValue = city;
        Long personValue = personId;
        Integer ratingMin = null;
        List<String> words = new ArrayList<>();
        for (String token : freeText.split("\\s+")) {
            if (token.isBlank()) {
                continue;
            }
            String lower = token.toLowerCase(Locale.ROOT);
            try {
                if (lower.startsWith("ext:")) {
                    words.add(token.substring(4));
                } else if (lower.startsWith("camera:")) {
                    cameraValue = token.substring(7);
                } else if (lower.startsWith("lens:")) {
                    lensValue = token.substring(5);
                } else if (lower.startsWith("city:")) {
                    cityValue = token.substring(5);
                } else if (lower.startsWith("person:")) {
                    personValue = Long.parseLong(token.substring(7));
                } else if (lower.startsWith("rating:")) {
                    String raw = token.substring(7).replace(">=", "").replace(">", "");
                    ratingMin = Integer.parseInt(raw);
                } else if (lower.matches("\\d{4}-\\d{2}")) {
                    YearMonth month = YearMonth.parse(token);
                    from = month.atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
                    to = month.plusMonths(1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
                } else if (lower.matches("\\d{4}-\\d{2}-\\d{2}")) {
                    from = LocalDate.parse(token).atStartOfDay().toInstant(ZoneOffset.UTC);
                    to = LocalDate.parse(token).plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
                } else if (lower.contains(":")) {
                    throw new BizException(ErrorCode.COM_002, "查询字段非法：" + token);
                } else {
                    words.add(token);
                }
            } catch (BizException e) {
                throw e;
            } catch (Exception e) {
                throw new BizException(ErrorCode.COM_002, "查询片段非法：" + token);
            }
        }
        String typeValue = type == null || type.isBlank() ? null : type.trim().toLowerCase(Locale.ROOT);
        if (typeValue != null && !List.of("image", "video", "live").contains(typeValue)) {
            throw new BizException(ErrorCode.SRH_003, "type 非法");
        }
        String sortValue = sort == null || sort.isBlank() ? "taken_desc" : sort.trim().toLowerCase(Locale.ROOT);
        if (!List.of("taken_desc", "taken_asc", "size_desc", "relevance").contains(sortValue)) {
            throw new BizException(ErrorCode.SRH_003);
        }
        return new SearchSpec(String.join(" ", words), libraries, from, to, blank(cameraValue),
                blank(lensValue), blank(cityValue), blank(country), tagIds == null ? List.of() : tagIds,
                personValue, typeValue, Boolean.TRUE.equals(fav), ratingMin, sortValue, viewerId,
                Math.max(1, page), Math.min(Math.max(size, 1), 200));
    }

    private static Instant parseInstant(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw);
        } catch (Exception e) {
            try {
                return java.time.OffsetDateTime.parse(raw).toInstant();
            } catch (Exception ex) {
                throw new BizException(ErrorCode.SRH_002, field + " 时间非法");
            }
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}