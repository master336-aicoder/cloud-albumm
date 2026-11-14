package com.cloudalbum.common.web;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** 自定义指标：ca_http_requests_total{method,uri,status}。 */
@Component
@RequiredArgsConstructor
public class MetricsFilter extends OncePerRequestFilter {

    private final MeterRegistry meterRegistry;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long started = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            String uri = request.getRequestURI();
            String route = uri.startsWith("/api/v1/") ? uri.replaceAll("/\\d+", "/{id}") : uri;
            meterRegistry.counter("ca_http_requests_total",
                    "method", request.getMethod(), "uri", route,
                    "status", String.valueOf(response.getStatus())).increment();
            meterRegistry.timer("ca_http_request_duration",
                    "method", request.getMethod(), "uri", route)
                    .record(System.nanoTime() - started, java.util.concurrent.TimeUnit.NANOSECONDS);
        }
    }
}