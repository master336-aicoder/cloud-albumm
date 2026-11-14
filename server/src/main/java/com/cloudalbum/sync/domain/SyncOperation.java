package com.cloudalbum.sync.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/** Outbox 幂等登记：同一用户同一 opId 只应用一次。 */
@Entity
@Table(name = "sync_op")
@Getter
@Setter
@NoArgsConstructor
public class SyncOperation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "op_id", nullable = false, length = 64)
    private String opId;

    @Lob
    @Column(name = "result_json")
    private String resultJson;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;
}