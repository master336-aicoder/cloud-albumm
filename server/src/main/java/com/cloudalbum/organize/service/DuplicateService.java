package com.cloudalbum.organize.service;

import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.organize.api.OrgDtos;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 去重建议：只建议不执行（ORG-R11）。哈希分组 + phash 汉明距离 ≤ 6。 */
@Service
@RequiredArgsConstructor
public class DuplicateService {

    private final AssetRepository assetRepository;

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

    private OrgDtos.DuplicateAsset toAsset(Asset asset) {
        return new OrgDtos.DuplicateAsset(asset.getId(), asset.getStorageKey(), asset.getSizeBytes());
    }
}