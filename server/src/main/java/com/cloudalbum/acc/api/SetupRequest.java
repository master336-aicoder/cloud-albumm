package com.cloudalbum.acc.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SetupRequest(
        @Size(max = 64) String instanceName,
        @NotBlank @Size(min = 3, max = 64) String username,
        @NotBlank @Size(max = 128) String password,
        @Size(max = 64) String displayName,
        @Size(max = 64) String libraryName) {
}