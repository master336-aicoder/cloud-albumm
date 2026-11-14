package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.service.LibraryService;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.Album;
import com.cloudalbum.organize.domain.AlbumAsset;
import com.cloudalbum.organize.repository.AlbumAssetRepository;
import com.cloudalbum.organize.repository.AlbumRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AlbumService {

    private static final int MAX_DEPTH = 8;

    private final AlbumRepository albumRepository;
    private final AlbumAssetRepository albumAssetRepository;
    private final AssetRepository assetRepository;
    private final LibraryService libraryService;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;
    private final SmartQueryService smartQueryService;
    private final com.cloudalbum.library.service.TimelineService timelineService;
    private final com.cloudalbum.acc.service.PermissionService permissionService;

    public List<OrgDtos.AlbumItem> list(Long libraryId) {
        List<Album> albums = libraryId == null ? albumRepository.findAll()
                : albumRepository.findByLibraryIdOrderByIdAsc(libraryId);
        return albums.stream().map(this::toItem).toList();
    }

    public OrgDtos.AlbumItem detail(Long id) {
        return toItem(getEntity(id));
    }

    @Transactional
    public OrgDtos.AlbumItem create(OrgDtos.CreateAlbumRequest request, Long ownerId) {
        permissionService.assertLibraryForUser(ownerId, request.libraryId(), "EDIT");
        libraryService.getEntity(request.libraryId());
        if (request.name() == null || request.name().isBlank()) {
            throw new BizException(ErrorCode.COM_002, "相册名称不能为空");
        }
        if (request.parentId() != null) {
            Album parent = getEntity(request.parentId());
            if (!parent.getLibraryId().equals(request.libraryId())) {
                throw new BizException(ErrorCode.COM_002, "父相册必须属于同一媒体库");
            }
            assertDepth(parent);
        }
        boolean smart = Boolean.TRUE.equals(request.isSmart()) || request.rule() != null;
        if (smart) {
            smartQueryService.validate(request.rule());
        }
        Album album = new Album();
        album.setLibraryId(request.libraryId());
        album.setOwnerId(ownerId);
        album.setName(request.name().trim());
        album.setDescription(request.description());
        album.setParentId(request.parentId());
        album.setSmart(smart);
        album.setKind(smart ? "SMART" : (request.kind() == null ? "MANUAL" : request.kind()));
        album.setRuleJson(writeJson(request.rule()));
        album = albumRepository.save(album);
        events.publishEvent(AuditEvent.of(ownerId, "ALBUM_CREATE", "ALBUM", album.getId()));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.upsert("ALBUM", album.getId(),
                album.getLibraryId(), Map.of("name", album.getName())));
        return toItem(album);
    }

    @Transactional
    public OrgDtos.AlbumItem update(Long id, OrgDtos.UpdateAlbumRequest request, Long actorId) {
        Album album = getEntity(id);
        permissionService.assertLibraryForUser(actorId, album.getLibraryId(), "EDIT");
        if (request.name() != null && !request.name().isBlank()) {
            album.setName(request.name().trim());
        }
        if (request.description() != null) {
            album.setDescription(request.description());
        }
        if (request.coverAssetId() != null) {
            if (!albumAssetRepository.findByAlbumIdAndAssetId(id, request.coverAssetId()).isPresent()) {
                throw new BizException(ErrorCode.ORG_003);
            }
            album.setCoverAssetId(request.coverAssetId());
        }
        if (request.parentId() != null) {
            if (request.parentId().equals(id)) {
                throw new BizException(ErrorCode.COM_002, "父相册不能是自身");
            }
            Album parent = getEntity(request.parentId());
            assertDepth(parent);
            album.setParentId(parent.getId());
        }
        albumRepository.save(album);
        events.publishEvent(AuditEvent.of(actorId, "ALBUM_UPDATE", "ALBUM", id));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.upsert("ALBUM", id,
                album.getLibraryId(), Map.of("name", album.getName())));
        return toItem(album);
    }

    @Transactional
    public void delete(Long id, Long actorId) {
        Album album = getEntity(id);
        permissionService.assertLibraryForUser(actorId, album.getLibraryId(), "EDIT");
        albumAssetRepository.findByAlbumIdOrderBySortOrderAsc(id).forEach(albumAssetRepository::delete);
        albumRepository.delete(album);
        events.publishEvent(AuditEvent.of(actorId, "ALBUM_DELETE", "ALBUM", id));
        events.publishEvent(com.cloudalbum.common.event.EntityChangedEvent.delete("ALBUM", id, album.getLibraryId()));
    }

    @Transactional
    public OrgDtos.AlbumAssetsResult addAssets(Long albumId, List<Long> assetIds, Long actorId) {
        Album album = getEntity(albumId);
        permissionService.assertLibraryForUser(actorId, album.getLibraryId(), "EDIT");
        if (assetIds == null || assetIds.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "assetIds 不能为空");
        }
        if (assetIds.size() > 500) {
            throw new BizException(ErrorCode.LIB_008);
        }
        int added = 0;
        int skipped = 0;
        int order = (int) albumAssetRepository.countByAlbumId(albumId);
        for (Long assetId : assetIds) {
            Asset asset = assetRepository.findById(assetId)
                    .filter(a -> a.getStatus() != AssetStatus.DELETED)
                    .orElseThrow(() -> new BizException(ErrorCode.LIB_003));
            if (!asset.getLibraryId().equals(album.getLibraryId())) {
                throw new BizException(ErrorCode.COM_002, "资产不属于该相册的媒体库");
            }
            if (albumAssetRepository.findByAlbumIdAndAssetId(albumId, assetId).isPresent()) {
                skipped++;
                continue;
            }
            AlbumAsset entry = new AlbumAsset();
            entry.setAlbumId(albumId);
            entry.setAssetId(assetId);
            entry.setSortOrder(order++);
            entry.setAddedBy(actorId);
            albumAssetRepository.save(entry);
            added++;
            if (album.getCoverAssetId() == null) {
                album.setCoverAssetId(assetId);
            }
        }
        album.setAssetCount(albumAssetRepository.countByAlbumId(albumId));
        albumRepository.save(album);
        events.publishEvent(AuditEvent.of(actorId, "ALBUM_ASSET_ADD", "ALBUM", albumId));
        return new OrgDtos.AlbumAssetsResult(added, skipped);
    }

    @Transactional
    public void removeAsset(Long albumId, Long assetId, Long actorId) {
        Album album = getEntity(albumId);
        permissionService.assertLibraryForUser(actorId, album.getLibraryId(), "EDIT");
        if (albumAssetRepository.findByAlbumIdAndAssetId(albumId, assetId).isEmpty()) {
            throw new BizException(ErrorCode.LIB_003, "资产不在该相册中");
        }
        albumAssetRepository.deleteByAlbumIdAndAssetId(albumId, assetId);
        album.setAssetCount(albumAssetRepository.countByAlbumId(albumId));
        if (assetId.equals(album.getCoverAssetId())) {
            album.setCoverAssetId(albumAssetRepository.findByAlbumIdOrderBySortOrderAsc(albumId).stream()
                    .findFirst().map(AlbumAsset::getAssetId).orElse(null));
        }
        albumRepository.save(album);
        events.publishEvent(AuditEvent.of(actorId, "ALBUM_ASSET_REMOVE", "ALBUM", albumId));
    }

    public Album getEntity(Long id) {
        return albumRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.ORG_001));
    }

    public List<Long> smartAssetIds(Album album, int limit) {
        return smartQueryService.matchingAssetIds(album.getLibraryId(), readRule(album.getRuleJson()), limit);
    }

    public List<Long> listAssetIds(Long albumId) {
        return albumAssetRepository.findByAlbumIdOrderBySortOrderAsc(albumId).stream()
                .map(AlbumAsset::getAssetId).toList();
    }

    public List<com.cloudalbum.library.api.TimelineItemDto> assets(Long albumId) {
        Album album = getEntity(albumId);
        if (album.isSmart()) {
            return assetRepository.findAllById(smartAssetIds(album, 200)).stream()
                    .map(timelineService::toItem).toList();
        }
        return listAssetIds(albumId).stream()
                .map(assetRepository::findById)
                .flatMap(java.util.Optional::stream)
                .map(timelineService::toItem).toList();
    }

    public OrgDtos.AlbumItem toItem(Album album) {
        long count = album.isSmart()
                ? smartQueryService.count(album.getLibraryId(), readRule(album.getRuleJson()))
                : albumAssetRepository.countByAlbumId(album.getId());
        return new OrgDtos.AlbumItem(album.getId(), album.getName(), album.getLibraryId(), album.getParentId(),
                album.getDescription(), album.getCoverAssetId(), count, album.isSmart(), album.getKind(),
                album.getCreatedAt());
    }

    private void assertDepth(Album parent) {
        int depth = 1;
        Album cursor = parent;
        while (cursor.getParentId() != null && depth < MAX_DEPTH + 1) {
            cursor = getEntity(cursor.getParentId());
            depth++;
        }
        if (depth > MAX_DEPTH) {
            throw new BizException(ErrorCode.COM_002, "相册层级超过上限");
        }
    }

    private String writeJson(Map<String, Object> rule) {
        if (rule == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(rule);
        } catch (Exception e) {
            throw new BizException(ErrorCode.ORG_008);
        }
    }

    public Map<String, Object> readRule(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }
}