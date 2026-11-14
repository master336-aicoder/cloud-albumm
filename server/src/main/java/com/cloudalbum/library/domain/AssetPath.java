package com.cloudalbum.library.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "asset_path")
@Getter
@Setter
@NoArgsConstructor
public class AssetPath {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "asset_id", nullable = false)
    private Long assetId;

    @Column(name = "backend_id", nullable = false)
    private Long backendId;

    @Column(name = "storage_key", nullable = false, length = 1024)
    private String storageKey;

    @Column(nullable = false, length = 16)
    private String role = "REPLICA";

    @Column(name = "size_bytes")
    private Long sizeBytes;

    private Instant mtime;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}