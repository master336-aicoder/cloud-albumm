package com.cloudalbum.library.repository;

import com.cloudalbum.library.domain.AssetVariant;
import com.cloudalbum.library.domain.SizeCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AssetVariantRepository extends JpaRepository<AssetVariant, Long> {

    Optional<AssetVariant> findByAssetIdAndSizeCode(Long assetId, SizeCode sizeCode);

    List<AssetVariant> findByAssetIdOrderBySizeCodeAsc(Long assetId);

    void deleteByAssetId(Long assetId);
}