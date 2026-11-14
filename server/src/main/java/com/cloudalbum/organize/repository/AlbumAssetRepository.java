package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.AlbumAsset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AlbumAssetRepository extends JpaRepository<AlbumAsset, Long> {

    List<AlbumAsset> findByAlbumIdOrderBySortOrderAsc(Long albumId);

    Optional<AlbumAsset> findByAlbumIdAndAssetId(Long albumId, Long assetId);

    long countByAlbumId(Long albumId);

    void deleteByAlbumIdAndAssetId(Long albumId, Long assetId);
}