package com.cloudalbum.acc.domain;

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

/**
 * 设备配对码：明文只返回一次，库中仅保存 SHA-256 摘要。
 */
@Entity
@Table(name = "device_pairing")
@Getter
@Setter
@NoArgsConstructor
public class DevicePairing {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code_hash", nullable = false, length = 64, unique = true)
    private String codeHash;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "device_name", length = 64)
    private String deviceName;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "used_device_id")
    private Long usedDeviceId;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    public boolean isUsable(Instant now) {
        return usedAt == null && expiresAt.isAfter(now);
    }

    public void consume(Long deviceId) {
        this.usedAt = Instant.now();
        this.usedDeviceId = deviceId;
    }
}