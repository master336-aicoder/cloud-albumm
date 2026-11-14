package com.cloudalbum.storage.spi;

/**
 * 能力位图：业务层先看能力再决定可用操作，禁止"试了才知道"。
 */
public record StorageCapabilities(
        boolean canWrite,
        boolean canMove,
        boolean canDelete,
        boolean supportsRange,
        boolean supportsPagedList,
        boolean supportsMtime,
        boolean supportsHash,
        int maxPathLength,
        int recommendedConcurrency) {

    public static StorageCapabilities readOnly(int maxPathLength) {
        return new StorageCapabilities(false, false, false, true, false, true, false, maxPathLength, 4);
    }
}