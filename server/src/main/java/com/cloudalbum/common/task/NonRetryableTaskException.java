package com.cloudalbum.common.task;

/** 不可自动重试的任务失败（如大文件下载），避免重复消耗网络与磁盘。 */
public class NonRetryableTaskException extends RuntimeException {

    private final String category;

    public NonRetryableTaskException(String category, String message) {
        super(message);
        this.category = category;
    }

    public NonRetryableTaskException(String category, String message, Throwable cause) {
        super(message, cause);
        this.category = category;
    }

    public String category() {
        return category;
    }
}