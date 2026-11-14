package com.cloudalbum.imp.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "upload_session")
@Getter
@Setter
@NoArgsConstructor
public class UploadSession {

    @Id
    @Column(length = 32)
    private String id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "library_id", nullable = false)
    private Long libraryId;

    @Column(name = "backend_id", nullable = false)
    private Long backendId;

    @Column(name = "target_path", nullable = false, length = 1024)
    private String targetPath;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(length = 64)
    private String sha256;

    @Column(name = "chunk_size", nullable = false)
    private int chunkSize;

    @Column(name = "chunk_total", nullable = false)
    private int chunkTotal;

    @Lob
    @Column(name = "received_bitmap")
    private String receivedBitmap;

    @Column(nullable = false, length = 16)
    private String status = "OPEN";

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "pending_review", nullable = false)
    private boolean pendingReview;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}