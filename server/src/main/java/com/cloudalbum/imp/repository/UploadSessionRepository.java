package com.cloudalbum.imp.repository;

import com.cloudalbum.imp.domain.UploadSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface UploadSessionRepository extends JpaRepository<UploadSession, String> {

    List<UploadSession> findByStatusAndExpiresAtBefore(String status, Instant now);

    List<UploadSession> findByUserIdAndStatusOrderByCreatedAtDesc(Long userId, String status);
}