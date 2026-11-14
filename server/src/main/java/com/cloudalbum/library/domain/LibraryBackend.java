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
@Table(name = "library_backend")
@Getter
@Setter
@NoArgsConstructor
public class LibraryBackend {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "library_id", nullable = false)
    private Long libraryId;

    @Column(name = "backend_id", nullable = false)
    private Long backendId;

    @Column(name = "include_subdir", nullable = false)
    private boolean includeSubdir = true;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "include_rules_json")
    private String includeRulesJson;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}