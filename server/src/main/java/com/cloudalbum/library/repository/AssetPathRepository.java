package com.cloudalbum.library.repository;

import com.cloudalbum.library.domain.AssetPath;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AssetPathRepository extends JpaRepository<AssetPath, Long> {

    List<AssetPath> findByAssetId(Long assetId);

    Optional<AssetPath> findByBackendIdAndStorageKey(Long backendId, String storageKey);

    void deleteByAssetId(Long assetId);
}