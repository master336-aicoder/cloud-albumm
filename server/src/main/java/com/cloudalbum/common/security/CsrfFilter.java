package com.cloudalbum.common.security;

import com.cloudalbum.common.config.AppProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Set;

/**
 * CSRF 双提交校验（NFR-SEC-003）：仅在 app.security.csrf.enabled=true 时生效。
 * Bearer 纯 API 客户端豁免；Cookie 会话必须携带与 Cookie 同值的 X-CSRF-Token。
 */
@Component
@RequiredArgsConstructor
public class CsrfFilter extends OncePerRequestFilter {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final String[] EXEMPT = {"/api/v1/auth/login", "/api/v1/auth/refresh",
            "/api/v1/setup", "/api/v1/s/", "/s/", "/api/v1/client:pair", "/api/v1/client/refresh",
            "/actuator/", "/v3/api-docs", "/swagger-ui"};

    private final AppProperties props;
    private final ObjectMapper objectMapper;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!props.getSecurity().getCsrf().isEnabled() || SAFE_METHODS.contains(request.getMethod())
                || request.getHeader(HttpHeaders.AUTHORIZATION) != null || isExempt(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }
        String cookieName = props.getSecurity().getCsrf().getCookie();
        String cookieValue = cookie(request, cookieName);
        String header = request.getHeader("X-CSRF-Token");
        if (cookieValue != null && header != null && constantTimeEquals(cookieValue, header)) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "code", "CA-COM-004", "message", "CSRF 校验失败", "data", Map.of(),
                "traceId", String.valueOf(org.slf4j.MDC.get("traceId"))));
    }

    private String cookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private boolean isExempt(String uri) {
        for (String prefix : EXEMPT) {
            if (uri.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}