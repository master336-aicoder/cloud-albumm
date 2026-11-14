package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.AssetTag;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AssetTagRepository extends JpaRepository<AssetTag, Long> {

    List<AssetTag> findByAssetId(Long assetId);

    boolean existsByAssetIdAndTagId(Long assetId, Long tagId);

    void deleteByAssetIdAndTagId(Long assetId, Long tagId);

    long countByTagId(Long tagId);
}