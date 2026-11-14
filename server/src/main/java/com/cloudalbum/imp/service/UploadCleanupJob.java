package com.cloudalbum.imp.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 上传临时区超时回收（IMP-05）。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadCleanupJob {

    private final UploadService uploadService;

    @Scheduled(fixedDelay = 30 * 60 * 1000L, initialDelay = 5 * 60 * 1000L)
    public void cleanup() {
        try {
            uploadService.cleanupExpired();
        } catch (Exception e) {
            log.warn("upload cleanup failed: {}", e.getMessage());
        }
    }
}