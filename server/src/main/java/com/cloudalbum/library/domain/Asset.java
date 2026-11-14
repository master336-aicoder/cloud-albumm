package com.cloudalbum.library.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "asset")
@Getter
@Setter
@NoArgsConstructor
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "library_id", nullable = false)
    private Long libraryId;

    @Column(name = "backend_id", nullable = false)
    private Long backendId;

    @Column(name = "storage_key", nullable = false, length = 1024)
    private String storageKey;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(nullable = false, length = 128)
    private String mime;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "source_mtime")
    private Instant sourceMtime;

    @Column(name = "source_etag", length = 128)
    private String sourceEtag;

    @Column(name = "content_hash", length = 64)
    private String contentHash;

    @Column(name = "phash")
    private Long phash;

    private Integer width;

    private Integer height;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "taken_at")
    private Instant takenAt;

    @Column(name = "time_inferred", nullable = false)
    private boolean timeInferred;

    @Column(name = "camera_make", length = 64)
    private String cameraMake;

    @Column(name = "camera_model", length = 96)
    private String cameraModel;

    @Column(length = 128)
    private String lens;

    @Column(name = "focal_length_mm")
    private BigDecimal focalLengthMm;

    @Column(name = "aperture_f")
    private BigDecimal apertureF;

    @Column(name = "exposure_time", length = 32)
    private String exposureTime;

    private Integer iso;

    @Column(name = "gps_lat")
    private BigDecimal gpsLat;

    @Column(name = "gps_lon")
    private BigDecimal gpsLon;

    @Column(name = "gps_city", length = 128)
    private String gpsCity;

    @Column(name = "gps_country", length = 64)
    private String gpsCountry;

    private Integer orientation;

    @Column(length = 2048)
    private String description;

    @Column(length = 128)
    private String placeholder;

    @Lob
    @Column(name = "exif_json")
    private String exifJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "exif_status", nullable = false, length = 16)
    private ExifStatus exifStatus = ExifStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "variant_status", nullable = false, length = 16)
    private VariantStatus variantStatus = VariantStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AssetStatus status = AssetStatus.ACTIVE;

    @Column(name = "miss_count", nullable = false)
    private int missCount;

    @Column(name = "duplicate_of")
    private Long duplicateOf;

    @Column(name = "is_video", nullable = false)
    private boolean video;

    @Column(name = "is_animated", nullable = false)
    private boolean animated;

    private Integer rating;

    @Column(name = "color_flag", length = 16)
    private String colorFlag;

    @Column(name = "pick_flag", length = 8)
    private String pickFlag;

    @Column(name = "is_primary", nullable = false)
    private boolean isPrimary = true;

    @Column(name = "missing_ignored", nullable = false)
    private boolean missingIgnored;

    @Column(name = "integrity_status", length = 16)
    private String integrityStatus;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;

    /** 扫描未见时调用：第一次仅置 MISSING 并计数。 */
    public void markMissing() {
        if (status == AssetStatus.DELETED) {
            return;
        }
        status = AssetStatus.MISSING;
        missCount++;
    }

    /** 连续两次未见后才允许墓碑化。 */
    public boolean confirmDeleted() {
        if (status == AssetStatus.MISSING && missCount >= 2) {
            status = AssetStatus.DELETED;
            deletedAt = Instant.now();
            return true;
        }
        return false;
    }
}