package com.cloudalbum.storage.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(name = "storage_backend")
@Getter
@Setter
@NoArgsConstructor
public class StorageBackend {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false, length = 16)
    private String protocol;

    @Lob
    @Column(name = "config_json", nullable = false)
    private String configJson = "{}";

    @Column(name = "root_path", nullable = false, length = 1024)
    private String rootPath;

    @Column(name = "read_only", nullable = false)
    private boolean readOnly = true;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private BackendStatus status = BackendStatus.UNKNOWN;

    @Lob
    @Column(name = "capabilities_json")
    private String capabilitiesJson;

    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;
}