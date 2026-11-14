package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.UserAssetState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface UserAssetStateRepository extends JpaRepository<UserAssetState, Long> {

    Optional<UserAssetState> findByUserIdAndAssetId(Long userId, Long assetId);

    List<UserAssetState> findByUserIdAndAssetIdIn(Long userId, List<Long> assetIds);

    List<UserAssetState> findByUserIdAndFavoriteTrue(Long userId);
}