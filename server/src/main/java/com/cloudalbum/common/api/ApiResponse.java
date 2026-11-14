package com.cloudalbum.common.api;

import org.slf4j.MDC;

/**
 * 统一响应包装：{code, message, data, traceId}。
 * code=0（数字）表示成功；业务错误使用 "CA-xxx-nnn" 字符串。
 */
public record ApiResponse<T>(Object code, String message, T data, String traceId) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, currentTraceId());
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(0, "ok", null, currentTraceId());
    }

    public static <T> ApiResponse<T> error(String code, String message, T data) {
        return new ApiResponse<>(code, message, data, currentTraceId());
    }

    private static String currentTraceId() {
        return MDC.get("traceId");
    }
}