package com.cloudalbum.organize.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.library.api.LibraryDtos;
import com.cloudalbum.library.api.LibraryOpsDtos;
import com.cloudalbum.library.service.AssetService;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.UserAssetState;
import com.cloudalbum.organize.repository.AssetTagRepository;
import com.cloudalbum.organize.repository.UserAssetStateRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 批量操作：逐条结果，不整批回滚（LIB-R04）。 */
@Service
@RequiredArgsConstructor
public class AssetBatchService {

    private final AssetService assetService;
    private final AlbumService albumService;
    private final TagService tagService;
    private final UserAssetStateRepository stateRepository;
    private final AssetTagRepository assetTagRepository;

    @Transactional
    public LibraryOpsDtos.BatchResult batch(Long userId, LibraryDtos.BatchRequest request) {
        if (request.assetIds() == null || request.assetIds().isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "assetIds 不能为空");
        }
        if (request.assetIds().size() > 500) {
            throw new BizException(ErrorCode.LIB_008);
        }
        String action = request.action() == null ? "" : request.action().toUpperCase(Locale.ROOT);
        int succeeded = 0;
        List<LibraryOpsDtos.BatchResult.Failure> failed = new ArrayList<>();
        for (Long assetId : request.assetIds()) {
            try {
                apply(userId, action, assetId, request);
                succeeded++;
            } catch (BizException e) {
                failed.add(new LibraryOpsDtos.BatchResult.Failure(assetId, e.getErrorCode().getCode()));
            } catch (Exception e) {
                failed.add(new LibraryOpsDtos.BatchResult.Failure(assetId, ErrorCode.COM_999.getCode()));
            }
        }
        return new LibraryOpsDtos.BatchResult(succeeded, failed);
    }

    private void apply(Long userId, String action, Long assetId, LibraryDtos.BatchRequest request) {
        switch (action) {
            case "FAVORITE", "UNFAVORITE" -> {
                assetService.getEntity(assetId);
                UserAssetState state = stateRepository.findByUserIdAndAssetId(userId, assetId)
                        .orElseGet(() -> {
                            UserAssetState created = new UserAssetState();
                            created.setUserId(userId);
                            created.setAssetId(assetId);
                            return created;
                        });
                state.setFavorite("FAVORITE".equals(action));
                stateRepository.save(state);
            }
            case "ADD_TO_ALBUM" -> {
                if (request.albumId() == null) {
                    throw new BizException(ErrorCode.COM_002, "albumId 不能为空");
                }
                albumService.addAssets(request.albumId(), List.of(assetId), userId);
            }
            case "REMOVE_FROM_ALBUM" -> {
                if (request.albumId() == null) {
                    throw new BizException(ErrorCode.COM_002, "albumId 不能为空");
                }
                albumService.removeAsset(request.albumId(), assetId, userId);
            }
            case "ADD_TAG" -> tagService.tagAsset(assetId,
                    new OrgDtos.TagAssetsRequest(request.tagIds(), null), userId);
            case "REMOVE_TAG" -> {
                if (request.tagIds() == null || request.tagIds().isEmpty()) {
                    throw new BizException(ErrorCode.COM_002, "tagIds 不能为空");
                }
                for (Long tagId : request.tagIds()) {
                    if (assetTagRepository.existsByAssetIdAndTagId(assetId, tagId)) {
                        assetTagRepository.deleteByAssetIdAndTagId(assetId, tagId);
                    }
                }
            }
            case "DELETE" -> assetService.softDelete(assetId, userId);
            default -> throw new BizException(ErrorCode.COM_002, "action 非法");
        }
    }
}