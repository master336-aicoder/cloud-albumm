package com.cloudalbum.acc.api;

import java.util.List;

public record UserDto(Long id, String username, String displayName, String email,
                      String role, List<String> permissions, String timezone) {
}