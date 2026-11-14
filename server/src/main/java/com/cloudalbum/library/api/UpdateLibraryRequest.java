package com.cloudalbum.library.api;

import jakarta.validation.constraints.Size;

public record UpdateLibraryRequest(
        @Size(max = 64) String name,
        @Size(max = 512) String description,
        Long coverAssetId,
        @Size(max = 64) String timezone) {
}