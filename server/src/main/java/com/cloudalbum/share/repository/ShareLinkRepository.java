package com.cloudalbum.share.repository;

import com.cloudalbum.share.domain.ShareLink;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShareLinkRepository extends JpaRepository<ShareLink, Long> {

    Optional<ShareLink> findByToken(String token);

    Optional<ShareLink> findByIdAndOwnerId(Long id, Long ownerId);

    Page<ShareLink> findByOwnerIdOrderByIdDesc(Long ownerId, Pageable pageable);

    Page<ShareLink> findByOwnerIdAndStatusOrderByIdDesc(Long ownerId, String status, Pageable pageable);

    List<ShareLink> findByStatus(String status);
}