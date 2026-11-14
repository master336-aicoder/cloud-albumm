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
@Table(name = "asset_variant")
@Getter
@Setter
@NoArgsConstructor
public class AssetVariant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "asset_id", nullable = false)
    private Long assetId;

    @Enumerated(EnumType.STRING)
    @Column(name = "size_code", nullable = false, length = 8)
    private SizeCode sizeCode;

    @Column(name = "rel_path", nullable = false, length = 1024)
    private String relPath;

    private Integer width;

    private Integer height;

    private Long bytes;

    @Column(name = "file_format", length = 16)
    private String fileFormat;

    @Column(nullable = false)
    private boolean upscaled;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private VariantStatus status = VariantStatus.READY;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}