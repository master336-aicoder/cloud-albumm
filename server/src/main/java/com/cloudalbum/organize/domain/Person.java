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
@Table(name = "person")
@Getter
@Setter
@NoArgsConstructor
public class Person {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "library_id", nullable = false)
    private Long libraryId;

    @Column(length = 64)
    private String name;

    @Column(name = "cluster_key", nullable = false, length = 64)
    private String clusterKey;

    @Column(name = "cover_asset_id")
    private Long coverAssetId;

    @Column(name = "face_count", nullable = false)
    private int faceCount;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}