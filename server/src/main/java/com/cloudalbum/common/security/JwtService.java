package com.cloudalbum.common.security;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

/**
 * JWT 签发与解析：access / refresh 双类型，HS256，不落库。
 */
@Slf4j
@Component
public class JwtService {

    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;
    private final String issuer;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public JwtService(AppProperties props) {
        AppProperties.Jwt jwt = props.getJwt();
        this.issuer = jwt.getIssuer();
        this.accessTtl = jwt.getAccessTtl();
        this.refreshTtl = jwt.getRefreshTtl();
        this.key = Keys.hmacShaKeyFor(resolveKey(props.getSecretKey()));
    }

    public TokenPair issueTokens(Long userId, String username, String displayName, String role, String sessionId) {
        Instant now = Instant.now();
        String access = build(userId, username, displayName, role, sessionId, TYPE_ACCESS,
                now, now.plus(accessTtl), "web");
        String refresh = build(userId, username, displayName, role, sessionId, TYPE_REFRESH,
                now, now.plus(refreshTtl), "refresh");
        return new TokenPair(access, refresh, accessTtl.toSeconds(), sessionId);
    }

    public JwtClaims parse(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(issuer)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return new JwtClaims(
                    Long.parseLong(claims.getSubject()),
                    claims.get("username", String.class),
                    claims.get("displayName", String.class),
                    claims.get("role", String.class),
                    claims.get("sid", String.class),
                    claims.get("type", String.class),
                    claims.getId(),
                    claims.getExpiration().toInstant());
        } catch (JwtException | IllegalArgumentException | NullPointerException e) {
            throw new BizException(ErrorCode.ACC_003, "令牌无效或已过期");
        }
    }

    public long accessTtlSeconds() {
        return accessTtl.toSeconds();
    }

    public long refreshTtlSeconds() {
        return refreshTtl.toSeconds();
    }

    private String build(Long userId, String username, String displayName, String role,
                         String sessionId, String type, Instant issuedAt, Instant expiresAt, String audience) {
        return Jwts.builder()
                .issuer(issuer)
                .subject(String.valueOf(userId))
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .claim("username", username)
                .claim("displayName", displayName)
                .claim("role", role)
                .claim("sid", sessionId)
                .claim("type", type)
                .audience().add(audience).and()
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    private byte[] resolveKey(String configured) {
        byte[] raw;
        if (configured == null || configured.isBlank()) {
            raw = new byte[32];
            new SecureRandom().nextBytes(raw);
            log.warn("APP_SECRET_KEY 未配置，已生成临时密钥；进程重启后令牌将全部失效");
        } else {
            try {
                raw = Base64.getDecoder().decode(configured);
            } catch (IllegalArgumentException e) {
                raw = configured.getBytes(StandardCharsets.UTF_8);
            }
        }
        if (raw.length < 32) {
            raw = sha256(raw);
        }
        return raw;
    }

    private byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record TokenPair(String accessToken, String refreshToken, long expiresIn, String sessionId) {
    }

    public record JwtClaims(Long userId, String username, String displayName, String role,
                            String sessionId, String type, String tokenId, Instant expiresAt) {
    }
}