package com.cloudalbum.common.config;

import com.cloudalbum.common.api.ApiResponse;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.security.JwtAuthFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

import java.io.IOException;

@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final AppProperties props;
    private final JwtAuthFilter jwtAuthFilter;
    private final com.cloudalbum.common.security.CsrfFilter csrfFilter;
    private final CorsConfigurationSource corsConfigurationSource;
    private final ObjectMapper objectMapper;

    @Bean
    public PasswordEncoder passwordEncoder() {
        AppProperties.Argon2 argon2 = props.getSecurity().getArgon2();
        // salt=16B, hash=32B, parallelism, memory(KiB), iterations
        return new Argon2PasswordEncoder(16, 32, argon2.getParallelism(),
                argon2.getMemoryKb(), argon2.getIterations());
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable) // Bearer 纯 API 客户端豁免；Cookie 场景启用见 NFR-SEC-003
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer.policy(
                                org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; "
                                        + "script-src 'self' 'unsafe-inline' 'unsafe-eval'; connect-src 'self' ws:")))
                .authorizeHttpRequests(auth -> auth
                        // 流式响应（StreamingResponseBody）完成后的 ASYNC 重新分发不应再次鉴权：
                        // 原始请求已通过过滤器链，ASYNC 阶段 SecurityContext 已清理，否则会误判 403。
                        .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC,
                                jakarta.servlet.DispatcherType.ERROR).permitAll()
                        .requestMatchers(anonymousEndpoints()).permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, exception) ->
                                writeError(response, 401, ErrorCode.COM_003))
                        .accessDeniedHandler((request, response, exception) ->
                                writeError(response, 403, ErrorCode.COM_004)))
                .addFilterBefore(csrfFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private String[] anonymousEndpoints() {
        java.util.List<String> endpoints = new java.util.ArrayList<>(java.util.List.of(
                "/api/v1/auth/login",
                "/api/v1/auth/refresh",
                "/api/v1/setup",
                "/api/v1/setup/status",
                "/api/v1/client:pair",
                "/api/v1/client/pair",
                "/api/v1/client/refresh",
                "/api/v1/client/capabilities",
                "/api/v1/s/**",
                "/api/v1/map/packs/*.pmtiles",
                "/s/**",
                "/actuator/health/**",
                "/actuator/info",
                "/v3/api-docs/**",
                "/swagger-ui/**",
                "/swagger-ui.html",
                "/favicon.ico",
                "/index.html",
                "/assets/**",
                "/fonts/**",
                "/geo/**",
                "/"
        ));
        // 单机模式：仅绑定 127.0.0.1 时开放优雅停机，供桌面 sidecar 使用
        if (props.getDesktop().isEnabled()) {
            endpoints.add("/actuator/shutdown");
        }
        return endpoints.toArray(String[]::new);
    }

    private void writeError(jakarta.servlet.http.HttpServletResponse response, int status, ErrorCode code)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        String traceId = org.slf4j.MDC.get("traceId");
        objectMapper.writeValue(response.getOutputStream(),
                new ApiResponse<>(code.getCode(), code.getDefaultMessage(), null, traceId));
    }
}