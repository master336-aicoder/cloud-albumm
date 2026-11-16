package com.cloudalbum.organize.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.service.AssetService;
import com.cloudalbum.organize.api.OrgDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 去重建议（ORG-R11）：只建议不自动执行。
 * 哈希分组识别完全相同文件；dHash(pHash) 汉明距离 ≤ 6 识别相似照片。
 */
@Service
@RequiredArgsConstructor
public class DuplicateService {

    private final AssetRepository assetRepository;
    private final AssetService assetService;
    private final ApplicationEventPublisher events;

    public List<OrgDtos.DuplicateGroup> suggest(Long libraryId) {
        List<Asset> assets = libraryId == null
                ? assetRepository.findByStatusAndMissingIgnoredFalse(AssetStatus.ACTIVE)
                : assetRepository.findByLibraryIdAndStatusAndMissingIgnoredFalse(libraryId, AssetStatus.ACTIVE);
        List<OrgDtos.DuplicateGroup> groups = new ArrayList<>();

        Map<String, List<Asset>> byHash = new HashMap<>();
        for (Asset asset : assets) {
            if (asset.getContentHash() != null) {
                byHash.computeIfAbsent(asset.getContentHash(), k -> new ArrayList<>()).add(asset);
            }
        }
        for (List<Asset> same : byHash.values()) {
            if (same.size() < 2) {
                continue;
            }
            Asset keeper = same.stream().filter(Asset::isPrimary).findFirst().orElse(same.get(0));
            List<Asset> copies = same.stream().filter(a -> !a.getId().equals(keeper.getId())).toList();
            long reclaim = copies.stream().mapToLong(Asset::getSizeBytes).sum();
            groups.add(new OrgDtos.DuplicateGroup("IDENTICAL", toAsset(keeper),
                    copies.stream().map(this::toAsset).toList(), reclaim, null));
        }

        List<Asset> withPhash = assets.stream().filter(a -> a.getPhash() != null).limit(2000).toList();
        for (int i = 0; i < withPhash.size(); i++) {
            for (int j = i + 1; j < withPhash.size(); j++) {
                Asset a = withPhash.get(i);
                Asset b = withPhash.get(j);
                if (a.getContentHash() != null && a.getContentHash().equals(b.getContentHash())) {
                    continue;
                }
                int distance = Long.bitCount(a.getPhash() ^ b.getPhash());
                if (distance <= 6) {
                    groups.add(new OrgDtos.DuplicateGroup("SIMILAR", toAsset(a), List.of(toAsset(b)),
                            b.getSizeBytes(), distance));
                    if (groups.size() >= 200) {
                        return groups;
                    }
                }
            }
            if (groups.size() >= 200) {
                break;
            }
        }
        return groups;
    }

    /**
     * 一键确认删除副本：逐条独立事务（{@link AssetService#softDelete}），走回收站。
     * 重复/不存在/无权限的 ID 计入 skipped，不影响其余条目。
     */
    public OrgDtos.DuplicateResolveResult resolve(List<Long> assetIds, Long actorId) {
        int deleted = 0;
        int skipped = 0;
        long reclaim = 0;
        for (Long id : assetIds) {
            if (id == null) {
                skipped++;
                continue;
            }
            Asset asset = assetRepository.findById(id).orElse(null);
            if (asset == null || asset.getStatus() == AssetStatus.DELETED) {
                skipped++;
                continue;
            }
            long size = asset.getSizeBytes();
            try {
                assetService.softDelete(id, actorId);
                deleted++;
                reclaim += size;
            } catch (BizException e) {
                skipped++;
            }
        }
        events.publishEvent(AuditEvent.of(actorId, "DUPLICATE_RESOLVE", "DUPLICATE", null));
        return new OrgDtos.DuplicateResolveResult(deleted, skipped, reclaim);
    }

    private OrgDtos.DuplicateAsset toAsset(Asset asset) {
        return new OrgDtos.DuplicateAsset(asset.getId(), asset.getStorageKey(), asset.getSizeBytes());
    }
}