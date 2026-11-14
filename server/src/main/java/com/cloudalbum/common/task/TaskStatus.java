package com.cloudalbum.common.task;

public enum TaskStatus {
    QUEUED, RUNNING, RESUMABLE, SUCCEEDED, FAILED, CANCELLED, REJECTED;

    public boolean terminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == REJECTED;
    }
}