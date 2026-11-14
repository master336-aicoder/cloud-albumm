package com.cloudalbum.storage.api;

import java.time.Instant;
import java.util.Map;

public record StorageBackendDto(Long id, String name, String protocol, String rootPath,
                                boolean readOnly, String status, Instant lastCheckedAt,
                                String lastError, Map<String, Object> capabilities,
                                Map<String, Object> config) {
}