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
@Table(name = "face_feedback")
@Getter
@Setter
@NoArgsConstructor
public class FaceFeedback {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "library_id", nullable = false)
    private Long libraryId;

    @Column(name = "person_a", nullable = false)
    private Long personA;

    @Column(name = "person_b", nullable = false)
    private Long personB;

    /** MUST_LINK / CANNOT_LINK */
    @Column(nullable = false, length = 16)
    private String kind;

    /** USER / RULE */
    @Column(nullable = false, length = 16)
    private String source = "USER";

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}