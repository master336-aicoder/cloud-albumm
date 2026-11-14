package com.cloudalbum.storage.api;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record UpdateBackendRequest(
        @Size(max = 64) String name,
        @Pattern(regexp = "local|mock|smb|ftp|sftp|webdav|s3") String protocol,
        @Size(max = 1024) String rootPath,
        Boolean readOnly,
        Map<String, Object> config) {
}