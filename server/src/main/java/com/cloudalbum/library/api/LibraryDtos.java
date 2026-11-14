package com.cloudalbum.library.api;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public final class LibraryDtos {

    private LibraryDtos() {
    }

    public record BatchRequest(@NotNull String action, @NotEmpty List<Long> assetIds, Long albumId,
                               Long tagId, List<Long> tagIds) {
    }
}