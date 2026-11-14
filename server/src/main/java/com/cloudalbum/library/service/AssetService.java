package com.cloudalbum.library.service;

import com.cloudalbum.common.event.AssetIndexedEvent;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.common.util.HashUtil;
import com.cloudalbum.library.api.AssetDetailDto;
import com.cloudalbum.library.api.UpdateAssetRequest;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.domain.AssetVariant;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.AssetVariantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AssetService {

    private final AssetRepository assetRepository;
    private final AssetVariantRepository variantRepository;
    private final TaskSubmitter taskSubmitter;
    private final ApplicationEventPublisher events;
    private final LibraryAccessGuard accessGuard;

    public Asset getEntity(Long id) {
        Asset asset = assetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.LIB_003));
        if (asset.getStatus() == AssetStatus.DELETED) {
            throw new BizException(ErrorCode.LIB_004);
        }
        return asset;
    }

    public AssetDetailDto detail(Long id, com.cloudalbum.common.security.CurrentUser user) {
        Asset asset = getEntity(id);
        accessGuard.assertLibrary(user.id(), asset.getLibraryId(), "VIEW");
        return toDetail(asset);
    }

    public AssetDetailDto detail(Long id) {
        return toDetail(getEntity(id));
    }

    private AssetDetailDto toDetail(Asset asset) {
        Long id = asset.getId();
        List<AssetDetailDto.VariantDto> variants = variantRepository.findByAssetIdOrderBySizeCodeAsc(id).stream()
                .map(v -> new AssetDetailDto.VariantDto(v.getSizeCode().name(), v.getWidth(), v.getHeight(), v.getBytes()))
                .toList();
        String version = asset.getContentHash() != null ? HashUtil.short8(asset.getContentHash()) : "v" + asset.getVersion();
        String thumbS = "/api/v1/assets/" + id + "/thumb?size=s&v=" + version;
        String thumbM = "/api/v1/assets/" + id + "/thumb?size=m&v=" + version;
        String content = "/api/v1/assets/" + id + "/content?v=" + version;
        String download = "/api/v1/assets/" + id + "/download?v=" + version;
        return new AssetDetailDto(
                asset.getId(), asset.getLibraryId(), asset.getFileName(), asset.getMime(), asset.getSizeBytes(),
                asset.getTakenAt(), asset.isTimeInferred(), asset.getWidth(), asset.getHeight(), asset.getOrientation(),
                new AssetDetailDto.CameraDto(asset.getCameraMake(), asset.getCameraModel(), asset.getLens(),
                        asset.getFocalLengthMm(), asset.getApertureF(), asset.getExposureTime(), asset.getIso()),
                new AssetDetailDto.GpsDto(asset.getGpsLat(), asset.getGpsLon(), asset.getGpsCity(), asset.getGpsCountry()),
                asset.getDescription(), variants, List.of(), List.of(),
                new AssetDetailDto.MyStateDto(false, asset.getRating()),
                new AssetDetailDto.CountsDto(0, 0),
                new AssetDetailDto.LinksDto(thumbS, thumbM, content, download),
                asset.getVersion());
    }

    @Transactional
    public AssetDetailDto update(Long id, UpdateAssetRequest request, com.cloudalbum.common.security.CurrentUser user) {
        AssertLibrary(user.id(), id, "EDIT");
        return updateInternal(id, request, user.id());
    }

    @Transactional
    public AssetDetailDto update(Long id, UpdateAssetRequest request, Long actorId) {
        AssertLibrary(actorId, id, "EDIT");
        return updateInternal(id, request, actorId);
    }

    private AssetDetailDto updateInternal(Long id, UpdateAssetRequest request, Long actorId) {
        Asset asset = getEntity(id);
        if (request.description() != null) {
            asset.setDescription(request.description());
        }
        if (request.takenAt() != null && !request.takenAt().isBlank()) {
            try {
                asset.setTakenAt(OffsetDateTime.parse(request.takenAt()).toInstant());
            } catch (Exception e) {
                try {
                    asset.setTakenAt(Instant.parse(request.takenAt()));
                } catch (Exception ex) {
                    throw new BizException(ErrorCode.LIB_012);
                }
            }
            asset.setTimeInferred(false);
        }
        assetRepository.save(asset);
        events.publishEvent(AssetIndexedEvent.upsert(asset.getId(), asset.getLibraryId(), asset.getBackendId(),
                Instant.now(), java.util.Map.of("fileName", asset.getFileName())));
        events.publishEvent(AuditEvent.of(actorId, "ASSET_UPDATE", "ASSET", id));
        return detail(id);
    }

    @Transactional
    public void softDelete(Long id, com.cloudalbum.common.security.CurrentUser user) {
        AssertLibrary(user.id(), id, "DELETE");
        softDeleteInternal(id, user.id());
    }

    @Transactional
    public void softDelete(Long id, Long actorId) {
        AssertLibrary(actorId, id, "DELETE");
        softDeleteInternal(id, actorId);
    }

    private void softDeleteInternal(Long id, Long actorId) {
        Asset asset = getEntity(id);
        if (asset.getStatus() == AssetStatus.DELETED) {
            throw new BizException(ErrorCode.LIB_011);
        }
        asset.setStatus(AssetStatus.DELETED);
        asset.setDeletedAt(Instant.now());
        assetRepository.save(asset);
        events.publishEvent(AssetIndexedEvent.delete(asset.getId(), asset.getLibraryId(), asset.getBackendId(), Instant.now()));
        events.publishEvent(AuditEvent.of(actorId, "ASSET_DELETE", "ASSET", id));
    }

    @Transactional
    public void queueThumbnail(Long assetId) {
        taskSubmitter.submit(TaskSpec.of(TaskType.THUMBNAIL, null, null,
                java.util.Map.of("assetId", assetId), "thumb:" + assetId, null));
    }

    private void AssertLibrary(Long userId, Long assetId, String permission) {
        Asset asset = getEntity(assetId);
        accessGuard.assertLibrary(userId, asset.getLibraryId(), permission);
    }
}