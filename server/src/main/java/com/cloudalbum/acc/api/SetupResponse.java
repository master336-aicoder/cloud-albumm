package com.cloudalbum.acc.api;

public record SetupResponse(String accessToken, long expiresIn, UserDto user) {
}