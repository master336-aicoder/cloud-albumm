package com.cloudalbum.system.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.system.domain.AuditLog;
import com.cloudalbum.system.repository.AuditLogRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 审计落库：异步执行，失败仅记录日志，不阻断主流程。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Async
    @EventListener
    public void onAudit(AuditEvent event) {
        try {
            AuditLog logEntry = new AuditLog();
            logEntry.setActorId(event.actorId());
            logEntry.setActionType(event.actionType());
            logEntry.setTargetType(event.targetType());
            logEntry.setTargetId(event.targetId());
            logEntry.setIp(event.ip());
            if (event.detail() != null && !event.detail().isEmpty()) {
                logEntry.setDetailJson(objectMapper.writeValueAsString(event.detail()));
            }
            auditLogRepository.save(logEntry);
        } catch (Exception e) {
            log.warn("audit write failed action={} target={}", event.actionType(), event.targetId(), e);
        }
    }
}