package com.cloudalbum.library.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateLibraryRequest(
        @NotBlank @Size(max = 64) String name,
        @Size(max = 512) String description,
        @Size(max = 64) String timezone,
        List<Long> backendIds) {
}