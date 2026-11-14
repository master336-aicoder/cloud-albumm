package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.AssetReaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AssetReactionRepository extends JpaRepository<AssetReaction, Long> {

    Optional<AssetReaction> findByAssetIdAndUserIdAndKind(Long assetId, Long userId, String kind);

    long countByAssetIdAndKind(Long assetId, String kind);
}