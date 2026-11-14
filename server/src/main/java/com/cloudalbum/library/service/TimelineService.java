package com.cloudalbum.library.service;

import com.cloudalbum.common.api.CursorPage;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.util.HashUtil;
import com.cloudalbum.library.api.TimelineItemDto;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * 时间轴 keyset 分页：cursor = "{takenAt}_{id}"，避免深翻 OFFSET。
 */
@Service
@RequiredArgsConstructor
public class TimelineService {

    private final AssetRepository assetRepository;

    public CursorPage<TimelineItemDto> timeline(Long libraryId, String cursorRaw, int limit) {
        int size = Math.min(Math.max(limit, 1), 200);
        TimelineCursor cursor = TimelineCursor.decode(cursorRaw);
        List<Asset> page = assetRepository.findTimeline(libraryId, AssetStatus.ACTIVE,
                cursor == null ? null : cursor.takenAt(),
                cursor == null ? null : cursor.id(),
                PageRequest.of(0, size + 1));
        boolean hasMore = page.size() > size;
        if (hasMore) {
            page = page.subList(0, size);
        }
        List<TimelineItemDto> items = page.stream().map(this::toItem).toList();
        String nextCursor = hasMore && !page.isEmpty()
                ? TimelineCursor.encode(page.get(page.size() - 1)) : null;
        return new CursorPage<>(items, nextCursor, hasMore);
    }

    public List<TimelineItemDto> unknownTime(Long libraryId, int limit) {
        return assetRepository.findByLibraryIdAndStatusAndTakenAtIsNullOrderByIdDesc(libraryId, AssetStatus.ACTIVE)
                .stream().limit(Math.min(Math.max(limit, 1), 200)).map(this::toItem).toList();
    }

    public TimelineItemDto toItem(Asset asset) {
        String version = asset.getContentHash() != null ? HashUtil.short8(asset.getContentHash()) : "v" + asset.getVersion();
        String thumb = "/api/v1/assets/" + asset.getId() + "/thumb?size=s&v=" + version;
        return new TimelineItemDto(asset.getId(), asset.getTakenAt(), asset.getWidth(), asset.getHeight(),
                asset.isVideo() ? "video" : "image", thumb, asset.getPlaceholder(), false, asset.getDurationMs());
    }

    public record TimelineCursor(Instant takenAt, Long id) {

        public static String encode(Asset asset) {
            if (asset.getTakenAt() == null) {
                return null;
            }
            return asset.getTakenAt() + "_" + asset.getId();
        }

        public static TimelineCursor decode(String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            int idx = raw.lastIndexOf('_');
            if (idx <= 0) {
                throw new BizException(ErrorCode.COM_002, "游标格式非法");
            }
            try {
                return new TimelineCursor(Instant.parse(raw.substring(0, idx)), Long.parseLong(raw.substring(idx + 1)));
            } catch (Exception e) {
                throw new BizException(ErrorCode.COM_002, "游标格式非法");
            }
        }
    }
}