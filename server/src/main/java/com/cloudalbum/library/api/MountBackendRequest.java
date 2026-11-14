package com.cloudalbum.library.api;

import jakarta.validation.constraints.NotNull;

public record MountBackendRequest(@NotNull Long backendId, Boolean includeSubdir) {
}