package com.cloudalbum.share.domain;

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
@Table(name = "share_link")
@Getter
@Setter
@NoArgsConstructor
public class ShareLink {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 32, unique = true)
    private String token;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "library_id")
    private Long libraryId;

    @Column(nullable = false, length = 16)
    private String scope;

    @Column(name = "target_id")
    private Long targetId;

    @Column(length = 128)
    private String title;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "allow_download", nullable = false)
    private boolean allowDownload = true;

    @Column(nullable = false)
    private boolean watermark;

    @Column(name = "hide_gps", nullable = false)
    private boolean hideGps = true;

    @Column(name = "max_views")
    private Integer maxViews;

    @Column(name = "view_count", nullable = false)
    private int viewCount;

    @Column(nullable = false, length = 16)
    private String status = "ACTIVE";

    @Column(name = "allow_original", nullable = false)
    private boolean allowOriginal = true;

    @Column(name = "signed_ttl_sec", nullable = false)
    private int signedTtlSec = 300;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;
}