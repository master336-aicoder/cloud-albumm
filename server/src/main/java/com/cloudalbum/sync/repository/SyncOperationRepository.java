package com.cloudalbum.sync.repository;

import com.cloudalbum.sync.domain.SyncOperation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SyncOperationRepository extends JpaRepository<SyncOperation, Long> {

    Optional<SyncOperation> findByUserIdAndOpId(Long userId, String opId);
}