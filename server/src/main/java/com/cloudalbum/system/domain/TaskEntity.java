package com.cloudalbum.system.domain;

import com.cloudalbum.common.task.TaskStatus;
import com.cloudalbum.common.task.TaskType;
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
@Table(name = "task")
@Getter
@Setter
@NoArgsConstructor
public class TaskEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TaskType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private TaskStatus status = TaskStatus.QUEUED;

    @Column(name = "library_id")
    private Long libraryId;

    @Column(name = "backend_id")
    private Long backendId;

    @Lob
    @Column(name = "payload_json")
    private String payloadJson;

    @Lob
    @Column(name = "cursor_json")
    private String cursorJson;

    @Column(nullable = false)
    private int progress;

    @Column(name = "total_units", nullable = false)
    private long totalUnits;

    @Column(name = "done_units", nullable = false)
    private long doneUnits;

    @Column(nullable = false)
    private int attempt;

    @Column(name = "idempotency_key", length = 96)
    private String idempotencyKey;

    @Column(name = "last_error", length = 1024)
    private String lastError;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}