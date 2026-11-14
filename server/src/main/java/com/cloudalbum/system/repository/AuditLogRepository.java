package com.cloudalbum.system.repository;

import com.cloudalbum.system.domain.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    Page<AuditLog> findAllByOrderByOccurredAtDesc(Pageable pageable);

    @Query("""
            select a from AuditLog a
            where (:actorId is null or a.actorId = :actorId)
              and (:action is null or a.actionType = :action)
              and (:targetType is null or a.targetType = :targetType)
              and (:from is null or a.occurredAt >= :from)
              and (:to is null or a.occurredAt < :to)
            order by a.occurredAt desc
            """)
    Page<AuditLog> findFiltered(@Param("actorId") Long actorId,
                                @Param("action") String action,
                                @Param("targetType") String targetType,
                                @Param("from") Instant from,
                                @Param("to") Instant to,
                                Pageable pageable);
}