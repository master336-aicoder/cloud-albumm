package com.cloudalbum.library.api;

import java.time.Instant;

public record LibraryStatsDto(long assetCount, long totalBytes, long imageCount, long videoCount,
                              String scanState, Instant lastScanAt) {
}