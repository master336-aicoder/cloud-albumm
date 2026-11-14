package com.cloudalbum.acc.api;

public record SetupStatusResponse(boolean initialized, String instanceName, long userCount) {
}