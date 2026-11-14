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

import java.time.Instant;

@Entity
@Table(name = "album_asset")
@Getter
@Setter
@NoArgsConstructor
public class AlbumAsset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "album_id", nullable = false)
    private Long albumId;

    @Column(name = "asset_id", nullable = false)
    private Long assetId;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "added_by", nullable = false)
    private Long addedBy;

    @Column(name = "added_at", insertable = false, updatable = false)
    private Instant addedAt;
}