package com.cloudalbum.storage.api;

import java.time.Instant;

public record BrowseItemDto(String path, String name, boolean directory, long size, Instant lastModified) {
}