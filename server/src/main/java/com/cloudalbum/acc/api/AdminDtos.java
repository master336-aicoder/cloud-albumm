package com.cloudalbum.acc.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

/** ACC 管理面 DTO 集合（避免 api 层依赖 domain）。 */
public final class AdminDtos {

    private AdminDtos() {
    }

    public record UserItem(Long id, String username, String displayName, String email, String role,
                           List<String> permissions, String timezone, String status, Instant createdAt) {
    }

    public record CreateUserRequest(@NotBlank @Size(max = 64) String username,
                                    @NotBlank String password,
                                    @Size(max = 64) String displayName,
                                    String role, @Size(max = 160) String email,
                                    @Size(max = 64) String timezone) {
    }

    public record UpdateUserRequest(@Size(max = 64) String displayName, String role, String status,
                                    @Size(max = 64) String timezone, String resetPassword) {
    }

    public record GroupItem(Long id, String name, Long ownerId, long memberCount, Instant createdAt) {
    }

    public record CreateGroupRequest(@NotBlank @Size(max = 64) String name) {
    }

    public record MemberItem(Long userId, String username, String displayName, String role) {
    }

    public record AddMemberRequest(Long userId, String role) {
    }

    public record GrantItem(Long id, String subjectType, Long subjectId, String resourceType,
                            Long resourceId, String permission, Instant createdAt) {
    }

    public record CreateGrantRequest(String subjectType, Long subjectId, String resourceType,
                                     Long resourceId, String permission) {
    }

    public record QuotaDto(Long quotaAssets, long usedAssets, Long quotaBytes, long usedBytes) {
    }

    public record UpdateQuotaRequest(Long quotaAssets, Long quotaBytes) {
    }

    public record PairingItem(Long id, String code, String deviceName, String platform, String status,
                              Instant expiresAt, Instant pairedAt, String deviceId) {
    }

    public record CreatePairingRequest(@Size(max = 128) String deviceName, @Size(max = 32) String platform) {
    }

    public record PairRequest(@NotBlank String code, @Size(max = 128) String deviceName,
                              @Size(max = 32) String platform) {
    }

    public record PairResponse(String accessToken, String refreshToken, long expiresIn, String deviceId) {
    }

    public record FavoriteState(boolean favorite) {
    }
}