package com.cloudalbum.acc.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/**
 * 客户端（桌面/移动）配对相关 DTO，契约见 11 §7.1 API-ACC-16 与 §7.9 CLT。
 */
public final class DeviceDtos {

    private DeviceDtos() {
    }

    /** 生成配对码时可附带设备名，便于管理端识别。 */
    public record CreatePairingRequest(@Size(max = 64) String deviceName) {
    }

    public record PairingCodeResponse(String code, Instant expiresAt, long ttlSeconds) {
    }

    public record DeviceDto(Long id, String deviceId, String name, String platform,
                            String clientVersion, Instant createdAt, Instant lastSeenAt,
                            boolean revoked, String userDisplayName) {
    }

    public record PairRequest(@NotBlank @Size(min = 6, max = 16) String code,
                              @Size(max = 64) String deviceName,
                              @Size(max = 32) String platform,
                              @Size(max = 32) String version) {
    }

    public record PairResponse(String accessToken, String refreshToken, long expiresIn,
                               String deviceId, UserDto user) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record CapabilitiesResponse(String protocolVersion, String minClientVersion,
                                       int maxChunkSize, List<String> features, Instant serverTime) {
    }
}