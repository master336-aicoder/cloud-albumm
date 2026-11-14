package com.cloudalbum.acc.api;

import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @Size(max = 64) String displayName,
        @Size(max = 64) String timezone,
        @Size(max = 128) String oldPassword,
        @Size(max = 128) String newPassword) {
}