package com.cloudalbum.share.service;

import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.common.api.CursorPage;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.library.api.TimelineItemDto;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.AssetVariantRepository;
import com.cloudalbum.library.service.AssetService;
import com.cloudalbum.library.service.TimelineService;
import com.cloudalbum.share.api.ShareDtos;
import com.cloudalbum.share.domain.ShareLink;
import com.cloudalbum.share.repository.ShareLinkRepository;
import com.cloudalbum.vie.service.ContentService;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

@Service
@RequiredArgsConstructor
public class ShareGuestService {

    private static final int MAX_UNLOCK_FAILURES = 5;
    private static final Duration UNLOCK_WINDOW = Duration.ofMinutes(10);

    private final ShareService shareService;
    private final ShareLinkRepository shareRepository;
    private final ShareSessionService sessionService;
    private final WatermarkService watermarkService;
    private final PasswordEncoder passwordEncoder;
    private final AssetService assetService;
    private final AssetRepository assetRepository;
    private final AssetVariantRepository variantRepository;
    private final com.cloudalbum.indexing.thumbnail.ThumbnailService thumbnailService;
    private final TimelineService timelineService;
    private final ContentService contentService;
    private final AppUserRepository userRepository;
    private final AppProperties props;

    private final Cache<String, AtomicInteger> unlockFailures = Caffeine.newBuilder()
            .maximumSize(10_000).expireAfterWrite(UNLOCK_WINDOW).build();

    public ShareDtos.ShareMeta meta(String token, String ip, String userAgent) {
        ShareLink share = shareService.requireGuest(token);
        share.setViewCount(share.getViewCount() + 1);
        shareRepository.save(share);
        shareService.log(share.getId(), "VIEW", null, ip, userAgent);
        long itemCount = shareService.scopedAssetIds(share).size();
        return new ShareDtos.ShareMeta(share.getTitle(), share.getScope(), itemCount,
                share.getPasswordHash() != null, share.isAllowDownload(), share.isAllowOriginal(),
                share.isWatermark(), shareService.ownerName(share.getOwnerId()));
    }

    public ShareDtos.UnlockResponse unlock(String token, String password, String ip, String userAgent) {
        ShareLink share = shareService.requireGuest(token);
        String key = share.getId() + "|" + (ip == null ? "unknown" : ip);
        AtomicInteger failures = unlockFailures.get(key, k -> new AtomicInteger());
        if (failures.get() >= MAX_UNLOCK_FAILURES) {
            throw new BizException(ErrorCode.SHR_011, "密码错误次数过多，请稍后再试", null, 600L);
        }
        if (share.getPasswordHash() == null || password == null
                || !passwordEncoder.matches(password, share.getPasswordHash())) {
            int remaining = MAX_UNLOCK_FAILURES - failures.incrementAndGet();
            shareService.log(share.getId(), "PASSWORD_FAIL", null, ip, userAgent);
            throw new BizException(ErrorCode.SHR_003, "密码错误",
                    java.util.Map.of("remainingAttempts", Math.max(remaining, 0)));
        }
        failures.set(0);
        ShareSessionService.Issued issued = sessionService.issue(share.getId());
        shareService.log(share.getId(), "UNLOCK", null, ip, userAgent);
        return new ShareDtos.UnlockResponse(issued.token(), issued.expiresIn());
    }

    public CursorPage<TimelineItemDto> items(String token, String session, String cursor, int limit) {
        ShareLink share = shareService.requireGuest(token);
        assertSession(share, session);
        int offset = parseCursor(cursor);
        int size = Math.min(Math.max(limit, 1), 120);
        List<Long> ids = shareService.scopedAssetIds(share);
        List<Long> slice = ids.stream().skip(offset).limit(size).toList();
        List<TimelineItemDto> items = slice.stream()
                .map(assetRepository::findById)
                .flatMap(java.util.Optional::stream)
                .map(timelineService::toItem)
                .toList();
        int next = offset + size;
        boolean hasMore = next < ids.size();
        return new CursorPage<>(items, hasMore ? String.valueOf(next) : null, hasMore);
    }

    public ResponseEntity<Object> thumb(String token, String session, Long assetId, String size) {
        ShareLink share = shareService.requireGuest(token);
        assertSession(share, session);
        Asset asset = inScopeAsset(share, assetId);
        com.cloudalbum.library.domain.SizeCode code;
        try {
            code = com.cloudalbum.library.domain.SizeCode.parse(size);
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.VIE_005);
        }
        Path path;
        if (share.isWatermark()) {
            path = watermarkService.compose(share.getId(), asset, shareService.ownerName(share.getOwnerId()));
        } else {
            path = thumbnailOf(asset, code);
        }
        if (!Files.exists(path)) {
            throw new BizException(ErrorCode.VIE_001);
        }
        try {
            return ResponseEntity.ok()
                    .contentType(MediaType.IMAGE_JPEG)
                    .contentLength(Files.size(path))
                    .cacheControl(org.springframework.http.CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                    .body(new FileSystemResource(path));
        } catch (Exception e) {
            throw new BizException(ErrorCode.VIE_001);
        }
    }

    public ResponseEntity<Object> content(String token, String session, Long assetId, String rangeHeader,
                                          boolean download, String ip, String userAgent) {
        ShareLink share = shareService.requireGuest(token);
        assertSession(share, session);
        Asset asset = inScopeAsset(share, assetId);
        if (download && !share.isAllowDownload()) {
            shareService.log(share.getId(), "DENIED", assetId, ip, userAgent);
            throw new BizException(ErrorCode.SHR_010);
        }
        if (!download && !share.isAllowOriginal()) {
            shareService.log(share.getId(), "DENIED", assetId, ip, userAgent);
            throw new BizException(ErrorCode.SHR_013);
        }
        ByteRange range = null;
        if (rangeHeader != null && !rangeHeader.isBlank()) {
            range = ByteRange.parse(rangeHeader, asset.getSizeBytes());
            if (range == null) {
                throw new BizException(ErrorCode.VIE_004);
            }
        }
        ContentService.StreamedContent content = contentService.open(asset, range);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(content.mime()));
        headers.setContentLength(content.length());
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        headers.setCacheControl("private, max-age=300");
        if (content.partial()) {
            headers.set(HttpHeaders.CONTENT_RANGE, "bytes " + range.startInclusive() + "-"
                    + range.endInclusive() + "/" + asset.getSizeBytes());
        }
        if (download) {
            headers.setContentDisposition(ContentDisposition.attachment()
                    .filename(asset.getFileName(), StandardCharsets.UTF_8).build());
            shareService.log(share.getId(), "DOWNLOAD", assetId, ip, userAgent);
        }
        StreamingResponseBody body = outputStream -> {
            try (content) {
                content.stream().transferTo(outputStream);
            } catch (Exception e) {
                throw new java.io.IOException("stream failed", e);
            }
        };
        HttpStatus status = content.partial() ? HttpStatus.PARTIAL_CONTENT : HttpStatus.OK;
        return ResponseEntity.status(status).headers(headers).body(body);
    }

    public ShareDtos.CollectionUploadResponse collectionUpload(String token, ShareDtos.CollectionUploadRequest request) {
        ShareLink share = shareService.requireGuest(token);
        if (!"COLLECT".equals(share.getScope())) {
            throw new BizException(ErrorCode.SHR_007);
        }
        Long backendId = request.backendId() == null || request.backendId().isBlank()
                ? null : Long.parseLong(request.backendId());
        return shareService.collectionUpload(share, request, backendId);
    }

    private Asset inScopeAsset(ShareLink share, Long assetId) {
        Asset asset = assetService.getEntity(assetId);
        if (!shareService.inScope(share, asset)) {
            throw new BizException(ErrorCode.SHR_007);
        }
        return asset;
    }

    private void assertSession(ShareLink share, String session) {
        if (share.getPasswordHash() == null) {
            return;
        }
        if (session == null || session.isBlank()) {
            throw new BizException(ErrorCode.SHR_003);
        }
        if (!sessionService.valid(session, share.getId())) {
            throw new BizException(ErrorCode.SHR_007);
        }
    }

    private Path thumbnailOf(Asset asset, com.cloudalbum.library.domain.SizeCode code) {
        var variant = thumbnailService.ensure(asset, code);
        return thumbnailService.resolve(variant);
    }

    private int parseCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(cursor.trim()));
        } catch (NumberFormatException e) {
            throw new BizException(ErrorCode.COM_002, "游标非法");
        }
    }
}