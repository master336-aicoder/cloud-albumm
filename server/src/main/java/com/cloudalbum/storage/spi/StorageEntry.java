package com.cloudalbum.storage.spi;

import java.time.Instant;

/**
 * 存储条目：目录或文件的轻量元数据。
 */
public record StorageEntry(
        String path,
        String name,
        boolean directory,
        long size,
        Instant lastModified,
        String etag,
        String mimeHint) {
}