package com.cloudalbum.library.api;

import java.time.Instant;
import java.util.List;

public record LibraryDto(Long id, String name, Long ownerId, String description,
                         long assetCount, long totalBytes, String scanState,
                         Instant lastScanAt, String coverUrl, String timezone, String dedupMode) {
}