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
 * 已配对客户端设备（桌面/移动）。
 * <p>refresh 令牌的 {@code sid} 与 {@link #sessionId} 一致；撤销后 refresh 立即失效。</p>
 */
@Entity
@Table(name = "client_device")
@Getter
@Setter
@NoArgsConstructor
public class ClientDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "device_key", nullable = false, length = 32, unique = true)
    private String deviceKey;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false, length = 32)
    private String platform;

    @Column(name = "client_version", length = 32)
    private String clientVersion;

    @Column(name = "session_id", nullable = false, length = 64)
    private String sessionId;

    @Column(name = "last_ip", length = 64)
    private String lastIp;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public void revoke() {
        if (revokedAt == null) {
            revokedAt = Instant.now();
        }
    }

    public void touch(String ip) {
        this.lastIp = ip;
        this.lastSeenAt = Instant.now();
    }
}