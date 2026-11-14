package com.cloudalbum.share.repository;

import com.cloudalbum.share.domain.ShareItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShareItemRepository extends JpaRepository<ShareItem, Long> {

    List<ShareItem> findByShareIdOrderBySortOrderAsc(Long shareId);

    Optional<ShareItem> findByShareIdAndAssetId(Long shareId, Long assetId);

    long countByShareId(Long shareId);

    void deleteByShareId(Long shareId);
}