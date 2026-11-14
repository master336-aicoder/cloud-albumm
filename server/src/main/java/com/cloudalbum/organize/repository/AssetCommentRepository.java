package com.cloudalbum.organize.repository;

import com.cloudalbum.organize.domain.AssetComment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssetCommentRepository extends JpaRepository<AssetComment, Long> {

    Page<AssetComment> findByAssetIdAndDeletedAtIsNullOrderByCreatedAtAsc(Long assetId, Pageable pageable);

    long countByAssetIdAndDeletedAtIsNull(Long assetId);
}