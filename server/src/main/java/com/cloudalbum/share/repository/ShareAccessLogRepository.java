package com.cloudalbum.share.repository;

import com.cloudalbum.share.domain.ShareAccessLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public interface ShareAccessLogRepository extends JpaRepository<ShareAccessLog, Long> {

    Page<ShareAccessLog> findByShareIdOrderByOccurredAtDesc(Long shareId, Pageable pageable);

    long countByShareIdAndActionTypeAndOccurredAtAfter(Long shareId, String actionType, Instant after);
}