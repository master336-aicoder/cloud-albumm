package com.cloudalbum.library.api;

import java.time.Instant;
import java.util.List;

public record LibraryDto(Long id, String name, Long ownerId, String description,
                         long assetCount, long totalBytes, String scanState,
                         Instant lastScanAt, String coverUrl, String timezone, String dedupMode,
                         List<MountedBackend> backends) {

    /** 库挂载的存储后端及其挂载目录（rootPath），用于列表与编辑回显。 */
    public record MountedBackend(Long backendId, String name, String protocol, String rootPath,
                                 boolean includeSubdir, boolean enabled) {
    }
}