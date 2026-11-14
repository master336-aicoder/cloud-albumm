package com.cloudalbum.share.service;

import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.organize.domain.Album;
import com.cloudalbum.organize.domain.AlbumAsset;
import com.cloudalbum.organize.repository.AlbumAssetRepository;
import com.cloudalbum.organize.repository.AlbumRepository;
import com.cloudalbum.share.api.ShareDtos;
import com.cloudalbum.share.domain.ShareAccessLog;
import com.cloudalbum.share.domain.ShareItem;
import com.cloudalbum.share.domain.ShareLink;
import com.cloudalbum.share.repository.ShareAccessLogRepository;
import com.cloudalbum.share.repository.ShareItemRepository;
import com.cloudalbum.share.repository.ShareLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ShareService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ALPHABET = "abcdefghijkmnopqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final ShareLinkRepository shareRepository;
    private final ShareItemRepository shareItemRepository;
    private final ShareAccessLogRepository accessRepository;
    private final AssetRepository assetRepository;
    private final AlbumRepository albumRepository;
    private final AlbumAssetRepository albumAssetRepository;
    private final LibraryRepository libraryRepository;
    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties props;
    private final ApplicationEventPublisher events;
    private final com.cloudalbum.imp.service.UploadService uploadService;
    private final com.cloudalbum.library.repository.LibraryBackendRepository libraryBackendRepository;
    private final com.cloudalbum.acc.service.PermissionService permissionService;

    public PageResult<ShareDtos.ShareItem> list(Long userId, int page, int size, String status) {
        var pageable = PageRequest.of(Math.max(0, page - 1), Math.min(Math.max(size, 1), 100));
        var result = (status == null || status.isBlank())
                ? shareRepository.findByOwnerIdOrderByIdDesc(userId, pageable)
                : shareRepository.findByOwnerIdAndStatusOrderByIdDesc(userId, status.toUpperCase(Locale.ROOT), pageable);
        List<ShareDtos.ShareItem> items = result.getContent().stream().map(this::toItem).toList();
        return new PageResult<>(items, result.getTotalElements(), Math.max(1, page), pageable.getPageSize(),
                result.hasNext());
    }

    @Transactional
    public ShareDtos.ShareItem create(Long userId, ShareDtos.CreateShareRequest request) {
        String scope = request.scope().trim().toUpperCase(Locale.ROOT);
        if (!List.of("ALBUM", "ASSETS", "LIBRARY", "COLLECT").contains(scope)) {
            throw new BizException(ErrorCode.COM_002, "scope 非法");
        }
        if (request.password() != null && !request.password().isBlank()
                && (request.password().length() < 4 || request.password().length() > 32)) {
            throw new BizException(ErrorCode.SHR_008);
        }
        int ttlDays = request.ttlDays() == null ? props.getShare().getDefaultTtlDays() : request.ttlDays();
        if (ttlDays < 1 || ttlDays > props.getShare().getMaxTtlDays()) {
            throw new BizException(ErrorCode.SHR_012);
        }
        Long libraryId = null;
        String title = request.title();
        if ("ALBUM".equals(scope)) {
            Album album = albumRepository.findById(request.targetId())
                    .orElseThrow(() -> new BizException(ErrorCode.ORG_001));
            if (!album.getOwnerId().equals(userId)) {
                throw new BizException(ErrorCode.COM_004, "相册不属于当前用户");
            }
            libraryId = album.getLibraryId();
            if (title == null || title.isBlank()) {
                title = album.getName();
            }
        } else if ("ASSETS".equals(scope)) {
            List<Long> ids = request.assetIds();
            if (ids == null || ids.isEmpty()) {
                throw new BizException(ErrorCode.COM_002, "assetIds 不能为空");
            }
            if (ids.size() > props.getShare().getMaxItems()) {
                throw new BizException(ErrorCode.SHR_009);
            }
            Asset first = assetRepository.findById(ids.get(0))
                    .orElseThrow(() -> new BizException(ErrorCode.LIB_003));
            libraryId = first.getLibraryId();
        } else if ("LIBRARY".equals(scope)) {
            libraryId = request.targetId();
            if (libraryId == null || libraryRepository.findById(libraryId).isEmpty()) {
                throw new BizException(ErrorCode.LIB_001);
            }
        } else if ("COLLECT".equals(scope)) {
            libraryId = request.targetId();
            if (libraryId == null || libraryRepository.findById(libraryId).isEmpty()) {
                throw new BizException(ErrorCode.LIB_001);
            }
        }

        ShareLink share = new ShareLink();
        share.setToken(nextToken());
        permissionService.assertLibraryForUser(userId, libraryId, "EDIT");
        share.setOwnerId(userId);
        share.setLibraryId(libraryId);
        share.setScope(scope);
        share.setTargetId(request.targetId());
        share.setTitle(title == null || title.isBlank() ? "分享" : title);
        share.setPasswordHash(request.password() == null || request.password().isBlank()
                ? null : passwordEncoder.encode(request.password()));
        share.setExpiresAt(Instant.now().plus(Duration.ofDays(ttlDays)));
        share.setMaxViews(request.maxViews());
        share.setAllowDownload(Boolean.TRUE.equals(request.allowDownload()));
        share.setAllowOriginal(Boolean.TRUE.equals(request.allowOriginal()));
        share.setHideGps(request.hideGps() == null || request.hideGps());
        share.setWatermark(Boolean.TRUE.equals(request.watermark()));
        share.setStatus("ACTIVE");
        share = shareRepository.save(share);

        if ("ASSETS".equals(scope)) {
            int order = 0;
            for (Long assetId : request.assetIds()) {
                if (assetRepository.findById(assetId).isEmpty()) {
                    continue;
                }
                ShareItem item = new ShareItem();
                item.setShareId(share.getId());
                item.setAssetId(assetId);
                item.setSortOrder(order++);
                shareItemRepository.save(item);
            }
        }
        events.publishEvent(AuditEvent.of(userId, "SHARE_CREATE", "SHARE", share.getId()));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.upsert("SHARE", share.getId(),
                share.getLibraryId(), Map.of("scope", share.getScope())));
        return toItem(share);
    }

    @Transactional
    public ShareDtos.ShareItem update(Long userId, Long id, ShareDtos.UpdateShareRequest request) {
        ShareLink share = owned(userId, id);
        if (request.status() != null && !request.status().isBlank()) {
            String status = request.status().toUpperCase(Locale.ROOT);
            if (!List.of("ACTIVE", "REVOKED", "EXPIRED").contains(status)) {
                throw new BizException(ErrorCode.COM_002, "status 非法");
            }
            share.setStatus(status);
        }
        if (request.ttlDays() != null) {
            if (request.ttlDays() < 1 || request.ttlDays() > props.getShare().getMaxTtlDays()) {
                throw new BizException(ErrorCode.SHR_012);
            }
            share.setExpiresAt(Instant.now().plus(Duration.ofDays(request.ttlDays())));
        }
        if (request.allowDownload() != null) {
            share.setAllowDownload(request.allowDownload());
        }
        if (request.allowOriginal() != null) {
            share.setAllowOriginal(request.allowOriginal());
        }
        if (request.watermark() != null) {
            share.setWatermark(request.watermark());
        }
        if (request.password() != null) {
            if (request.password().isBlank()) {
                share.setPasswordHash(null);
            } else if (request.password().length() < 4 || request.password().length() > 32) {
                throw new BizException(ErrorCode.SHR_008);
            } else {
                share.setPasswordHash(passwordEncoder.encode(request.password()));
            }
        }
        shareRepository.save(share);
        events.publishEvent(AuditEvent.of(userId, "SHARE_UPDATE", "SHARE", id));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.upsert("SHARE", id,
                share.getLibraryId(), Map.of("status", share.getStatus())));
        return toItem(share);
    }

    @Transactional
    public void delete(Long userId, Long id) {
        ShareLink share = owned(userId, id);
        shareItemRepository.deleteByShareId(id);
        shareRepository.delete(share);
        events.publishEvent(AuditEvent.of(userId, "SHARE_DELETE", "SHARE", id));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.delete("SHARE", id, share.getLibraryId()));
    }

    public PageResult<ShareDtos.AccessItem> accesses(Long userId, Long id, int page, int size) {
        owned(userId, id);
        var result = accessRepository.findByShareIdOrderByOccurredAtDesc(id,
                PageRequest.of(Math.max(0, page - 1), Math.min(Math.max(size, 1), 100)));
        List<ShareDtos.AccessItem> items = result.getContent().stream()
                .map(a -> new ShareDtos.AccessItem(a.getId(), a.getActionType(), a.getIp(),
                        a.getUserAgent(), a.getOccurredAt()))
                .toList();
        return new PageResult<>(items, result.getTotalElements(), Math.max(1, page), result.getSize(),
                result.hasNext());
    }

    public ShareLink owned(Long userId, Long id) {
        return shareRepository.findById(id)
                .filter(s -> s.getOwnerId().equals(userId))
                .orElseThrow(() -> new BizException(ErrorCode.SHR_002));
    }

    public void log(Long shareId, String action, Long assetId, String ip, String userAgent) {
        ShareAccessLog log = new ShareAccessLog();
        log.setShareId(shareId);
        log.setAssetId(assetId);
        log.setActionType(action);
        log.setIp(ip);
        log.setUserAgent(userAgent == null ? null : userAgent.substring(0, Math.min(userAgent.length(), 500)));
        accessRepository.save(log);
    }

    public boolean inScope(ShareLink share, Asset asset) {
        if (!asset.getLibraryId().equals(share.getLibraryId())) {
            return false;
        }
        return switch (share.getScope()) {
            case "ALBUM" -> albumAssetRepository.findByAlbumIdAndAssetId(share.getTargetId(), asset.getId()).isPresent();
            case "ASSETS" -> shareItemRepository.findByShareIdAndAssetId(share.getId(), asset.getId()).isPresent();
            case "LIBRARY" -> true;
            default -> false;
        };
    }

    public List<Long> scopedAssetIds(ShareLink share) {
        return switch (share.getScope()) {
            case "ALBUM" -> albumAssetRepository.findByAlbumIdOrderBySortOrderAsc(share.getTargetId()).stream()
                    .map(AlbumAsset::getAssetId).toList();
            case "ASSETS" -> shareItemRepository.findByShareIdOrderBySortOrderAsc(share.getId()).stream()
                    .map(ShareItem::getAssetId).toList();
            case "LIBRARY" -> assetRepository.findByLibraryIdAndStatus(share.getLibraryId(), AssetStatus.ACTIVE)
                    .stream().map(Asset::getId).limit(props.getShare().getMaxItems()).toList();
            default -> List.of();
        };
    }

    public ShareDtos.ShareItem toItem(ShareLink share) {
        String base = "/s/";
        Instant lastAccess = accessRepository.findByShareIdOrderByOccurredAtDesc(share.getId(),
                PageRequest.of(0, 1)).getContent().stream().findFirst()
                .map(ShareAccessLog::getOccurredAt).orElse(null);
        return new ShareDtos.ShareItem(share.getId(), share.getToken(), base + share.getToken(),
                share.getScope(), share.getTitle(), share.getStatus(), share.getExpiresAt(),
                share.getViewCount(), share.isAllowDownload(), share.isAllowOriginal(), share.isWatermark(),
                share.getCreatedAt(), lastAccess);
    }

    public ShareLink requireGuest(String token) {
        ShareLink share = shareRepository.findByToken(token)
                .orElseThrow(() -> new BizException(ErrorCode.SHR_001));
        if ("REVOKED".equals(share.getStatus())) {
            throw new BizException(ErrorCode.SHR_004);
        }
        if ("EXPIRED".equals(share.getStatus())
                || (share.getExpiresAt() != null && share.getExpiresAt().isBefore(Instant.now()))) {
            throw new BizException(ErrorCode.SHR_005);
        }
        if (share.getMaxViews() != null && share.getMaxViews() > 0 && share.getViewCount() >= share.getMaxViews()) {
            throw new BizException(ErrorCode.SHR_006);
        }
        return share;
    }

    public String ownerName(Long userId) {
        return userRepository.findById(userId).map(u -> u.getDisplayName()).orElse("匿名");
    }

    /** 收集链接上传：由所有者身份创建会话，进入待审核队列。 */
    @Transactional
    public ShareDtos.CollectionUploadResponse collectionUpload(ShareLink share,
                                                               ShareDtos.CollectionUploadRequest request,
                                                               Long backendId) {
        Long resolved = backendId;
        if (resolved == null) {
            var mounts = libraryBackendRepository.findByLibraryIdAndEnabledTrue(share.getLibraryId());
            if (mounts.isEmpty()) {
                throw new BizException(ErrorCode.LIB_006);
            }
            resolved = mounts.get(0).getBackendId();
        }
        var response = uploadService.create(share.getOwnerId(),
                new com.cloudalbum.imp.api.UploadDtos.CreateUploadRequest(share.getLibraryId(), resolved,
                        request.fileName(), request.sizeBytes() == null ? 0 : request.sizeBytes(),
                        request.sha256(), request.mime(), request.targetPath()), true);
        return new ShareDtos.CollectionUploadResponse(response.instant(), response.uploadId(), response.assetId());
    }

    private String nextToken() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder token = new StringBuilder(22);
            for (int i = 0; i < 22; i++) {
                token.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
            }
            if (shareRepository.findByToken(token.toString()).isEmpty()) {
                return token.toString();
            }
        }
        throw new BizException(ErrorCode.COM_009, "令牌生成失败");
    }
}