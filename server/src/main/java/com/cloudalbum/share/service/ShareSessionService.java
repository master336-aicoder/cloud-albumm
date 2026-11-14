package com.cloudalbum.share.service;

import com.cloudalbum.common.config.AppProperties;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/** 分享访客会话：随机不透明令牌 + TTL（单实例内存态）。 */
@Component
public class ShareSessionService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final Cache<String, Session> sessions;
    private final Duration ttl;

    public ShareSessionService(AppProperties props) {
        this.ttl = props.getJwt().getShareSessionTtl();
        this.sessions = Caffeine.newBuilder()
                .maximumSize(50_000)
                .expireAfterWrite(ttl)
                .build();
    }

    public Issued issue(Long shareId) {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Instant expiresAt = Instant.now().plus(ttl);
        sessions.put(token, new Session(shareId, expiresAt));
        return new Issued(token, ttl.toSeconds());
    }

    public boolean valid(String token, Long shareId) {
        if (token == null || token.isBlank()) {
            return false;
        }
        Session session = sessions.getIfPresent(token);
        return session != null && session.shareId().equals(shareId) && session.expiresAt().isAfter(Instant.now());
    }

    public record Issued(String token, long expiresIn) {
    }

    public record Session(Long shareId, Instant expiresAt) {
    }
}