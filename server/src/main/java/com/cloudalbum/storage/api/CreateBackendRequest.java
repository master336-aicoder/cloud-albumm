package com.cloudalbum.storage.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

public record CreateBackendRequest(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Pattern(regexp = "local|mock|smb|ftp|sftp|webdav|s3") String protocol,
        @NotBlank @Size(max = 1024) String rootPath,
        Boolean readOnly,
        Map<String, Object> config) {
}