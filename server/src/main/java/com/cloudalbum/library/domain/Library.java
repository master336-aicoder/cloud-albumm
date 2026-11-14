package com.cloudalbum.library.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "library")
@Getter
@Setter
@NoArgsConstructor
public class Library {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "group_id")
    private Long groupId;

    @Column(length = 512)
    private String description;

    @Column(nullable = false, length = 64)
    private String timezone = "Asia/Shanghai";

    @Column(name = "cover_asset_id")
    private Long coverAssetId;

    @Column(name = "asset_count", nullable = false)
    private long assetCount;

    @Column(name = "total_bytes", nullable = false)
    private long totalBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "scan_state", nullable = false, length = 32)
    private ScanState scanState = ScanState.IDLE;

    @Column(name = "last_scan_at")
    private Instant lastScanAt;

    @Column(name = "dedup_mode", nullable = false, length = 16)
    private String dedupMode = "MERGE";

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;
}