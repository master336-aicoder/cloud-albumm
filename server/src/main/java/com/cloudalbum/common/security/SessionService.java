package com.cloudalbum.common.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * 设备会话登记（进程内）。重启后失效，多实例时替换为 Redis。
 */
@Component
public class SessionService {

    private final Cache<String, SessionInfo> sessions = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterAccess(Duration.ofDays(7))
            .build();

    private final Cache<String, Boolean> revoked = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(15))
            .build();

    public String register(Long userId, String ip, String userAgent) {
        String sid = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        Instant now = Instant.now();
        sessions.put(sid, new SessionInfo(sid, userId, ip, userAgent, now, now));
        return sid;
    }

    public void touch(String sid) {
        if (sid == null) {
            return;
        }
        SessionInfo info = sessions.getIfPresent(sid);
        if (info != null) {
            sessions.put(sid, info.touched());
        }
    }

    public boolean isRevoked(String sid) {
        return sid != null && revoked.getIfPresent(sid) != null;
    }

    public java.util.Optional<SessionInfo> find(String sid) {
        return java.util.Optional.ofNullable(sessions.getIfPresent(sid));
    }

    public void revoke(String sid) {
        if (sid == null) {
            return;
        }
        sessions.invalidate(sid);
        revoked.put(sid, Boolean.TRUE);
    }

    public List<SessionInfo> list(Long userId) {
        return sessions.asMap().values().stream()
                .filter(s -> s.userId().equals(userId))
                .sorted(Comparator.comparing(SessionInfo::lastSeenAt).reversed())
                .toList();
    }

    public void revokeAllExcept(Long userId, String keepSid) {
        list(userId).stream()
                .filter(s -> !s.id().equals(keepSid))
                .forEach(s -> revoke(s.id()));
    }

    public long activeCount() {
        return sessions.estimatedSize();
    }

    public record SessionInfo(String id, Long userId, String ip, String userAgent,
                              Instant createdAt, Instant lastSeenAt) {

        public SessionInfo touched() {
            return new SessionInfo(id, userId, ip, userAgent, createdAt, Instant.now());
        }

        public String maskedIp() {
            if (ip == null || ip.isBlank()) {
                return "unknown";
            }
            int idx = ip.lastIndexOf('.');
            if (idx > 0) {
                return ip.substring(0, idx) + ".x";
            }
            int colon = ip.lastIndexOf(':');
            if (colon > 0) {
                return ip.substring(0, colon) + ":x";
            }
            return "unknown";
        }
    }
}