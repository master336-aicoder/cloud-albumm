package com.cloudalbum.storage.api;

public record ConnectionTestDto(boolean ok, long latencyMs, String code, String message) {
}