package com.cloudalbum.common.security;

/**
 * 已认证用户上下文（仅基础字段，不依赖业务实体）。
 */
public record CurrentUser(Long id, String username, String displayName, String role, String sessionId) {

    public boolean isOwner() {
        return "OWNER".equals(role);
    }

    public boolean isAdminLike() {
        return "OWNER".equals(role) || "ADMIN".equals(role);
    }
}