package com.cloudalbum.storage.spi;

public record ConnectionTestResult(boolean ok, long latencyMs, String code, String message) {

    public static ConnectionTestResult ok(long latencyMs) {
        return new ConnectionTestResult(true, latencyMs, "OK", "connected");
    }

    public static ConnectionTestResult fail(long latencyMs, String code, String message) {
        return new ConnectionTestResult(false, latencyMs, code, message);
    }
}