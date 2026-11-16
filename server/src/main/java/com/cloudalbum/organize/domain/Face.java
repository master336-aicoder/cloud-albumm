package com.cloudalbum.organize.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "face")
@Getter
@Setter
@NoArgsConstructor
public class Face {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "library_id", nullable = false)
    private Long libraryId;

    @Column(name = "asset_id", nullable = false)
    private Long assetId;

    @Column(name = "person_id")
    private Long personId;

    @Column(name = "bbox_x", nullable = false)
    private int bboxX;

    @Column(name = "bbox_y", nullable = false)
    private int bboxY;

    @Column(name = "bbox_w", nullable = false)
    private int bboxW;

    @Column(name = "bbox_h", nullable = false)
    private int bboxH;

    @Column(name = "landmarks_json", length = 512)
    private String landmarksJson;

    @Column(nullable = false, precision = 5, scale = 4)
    private BigDecimal score;

    private BigDecimal yaw;

    private BigDecimal quality;

    @Column(nullable = false)
    private byte[] embedding;

    @Column(name = "model_version", nullable = false, length = 64)
    private String modelVersion;

    @Column(name = "needs_review", nullable = false)
    private boolean needsReview;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;
}