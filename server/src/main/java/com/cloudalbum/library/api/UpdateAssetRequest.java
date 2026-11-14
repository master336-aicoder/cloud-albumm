package com.cloudalbum.library.api;

import jakarta.validation.constraints.Size;

public record UpdateAssetRequest(@Size(max = 2048) String description, String takenAt) {
}