package com.cloudalbum.sync.service;

import com.cloudalbum.common.event.AssetIndexedEvent;
import com.cloudalbum.sync.domain.ChangeLog;
import com.cloudalbum.sync.repository.ChangeLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 变更流写入：本地优先；失败不阻断主流程（SSE 仍可后续补拉）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChangeFeedService {

    private final ChangeLogRepository changeLogRepository;
    private final SsePublisher ssePublisher;
    private final ObjectMapper objectMapper;

    @EventListener
    public void onAssetIndexed(AssetIndexedEvent event) {
        try {
            ChangeLog change = new ChangeLog();
            change.setLibraryId(event.libraryId());
            change.setEntityType("ASSET");
            change.setEntityId(event.assetId());
            change.setOp(event.op());
            if (event.payload() != null && !event.payload().isEmpty()) {
                change.setPayloadJson(objectMapper.writeValueAsString(event.payload()));
            }
            change = changeLogRepository.save(change);
            ssePublisher.publish(change);
        } catch (Exception e) {
            log.warn("change feed write failed asset={}", event.assetId(), e);
        }
    }

    public void publishTask(Long taskId, String type, int progress, String status) {
        ssePublisher.publishTask(taskId, type, progress, status);
    }

    /** 非资产实体的变更流（相册/标签/人物/分享）。 */
    @EventListener
    public void onEntityChanged(com.cloudalbum.common.event.EntityChangedEvent event) {
        try {
            ChangeLog change = new ChangeLog();
            change.setLibraryId(event.libraryId());
            change.setEntityType(event.entityType());
            change.setEntityId(event.entityId());
            change.setOp(event.op());
            if (event.payload() != null && !event.payload().isEmpty()) {
                change.setPayloadJson(objectMapper.writeValueAsString(event.payload()));
            }
            change = changeLogRepository.save(change);
            ssePublisher.publish(change);
        } catch (Exception e) {
            log.warn("change feed write failed entity={}:{}", event.entityType(), event.entityId(), e);
        }
    }
}