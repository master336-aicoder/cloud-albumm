package com.cloudalbum.sync.repository;

import com.cloudalbum.sync.domain.ChangeLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeLogRepository extends JpaRepository<ChangeLog, Long> {

    Page<ChangeLog> findBySeqGreaterThanOrderBySeqAsc(Long since, Pageable pageable);
}