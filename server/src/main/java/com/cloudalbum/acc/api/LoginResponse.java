package com.cloudalbum.acc.api;

public record LoginResponse(String accessToken, long expiresIn, UserDto user) {
}