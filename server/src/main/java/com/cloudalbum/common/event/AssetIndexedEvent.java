package com.cloudalbum.common.event;

import java.time.Instant;
import java.util.Map;

/**
 * 资产索引完成事件：sync 写变更流，vie 可预生成派生件。
 */
public record AssetIndexedEvent(Long assetId, Long libraryId, Long backendId,
                                String op, Instant at, Map<String, Object> payload) {

    public static AssetIndexedEvent upsert(Long assetId, Long libraryId, Long backendId,
                                           Instant at, Map<String, Object> payload) {
        return new AssetIndexedEvent(assetId, libraryId, backendId, "UPSERT", at, payload);
    }

    public static AssetIndexedEvent delete(Long assetId, Long libraryId, Long backendId, Instant at) {
        return new AssetIndexedEvent(assetId, libraryId, backendId, "DELETE", at, Map.of());
    }
}