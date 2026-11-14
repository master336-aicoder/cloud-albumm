package com.cloudalbum.system.service;

import com.cloudalbum.common.api.PageResult;
import com.cloudalbum.common.security.SessionService;
import com.cloudalbum.common.task.TaskStatus;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.storage.repository.StorageBackendRepository;
import com.cloudalbum.system.api.AuditLogDto;
import com.cloudalbum.system.repository.AuditLogRepository;
import com.cloudalbum.system.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SystemService {

    private final AssetRepository assetRepository;
    private final LibraryRepository libraryRepository;
    private final StorageBackendRepository storageBackendRepository;
    private final TaskRepository taskRepository;
    private final AuditLogRepository auditLogRepository;
    private final SessionService sessionService;

    public Map<String, Object> summary() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("libraries", libraryRepository.count());
        data.put("assets", assetRepository.countByStatus(AssetStatus.ACTIVE));
        data.put("storageBytes", assetRepository.sumAllSizeBytes(AssetStatus.ACTIVE));
        data.put("backends", storageBackendRepository.count());
        data.put("tasks", taskRepository.count());
        data.put("tasksSucceeded", taskRepository.countByStatus(TaskStatus.SUCCEEDED));
        data.put("tasksFailed", taskRepository.countByStatus(TaskStatus.FAILED));
        data.put("tasksQueued", taskRepository.countByStatus(TaskStatus.QUEUED));
        data.put("assetsMissing", assetRepository.countByStatus(AssetStatus.MISSING));
        data.put("assetsDeleted", assetRepository.countByStatus(AssetStatus.DELETED));
        data.put("activeSessions", sessionService.activeCount());
        data.put("caHttpRequestsTotalCapability", "actuator");
        return data;
    }

    public PageResult<AuditLogDto> auditLogs(int page, int size) {
        return auditLogs(null, null, null, null, null, page, size);
    }

    public PageResult<AuditLogDto> auditLogs(Long actorId, String action, String targetType,
                                             Instant from, Instant to, int page, int size) {
        int pageNumber = Math.max(1, page);
        int pageSize = Math.min(Math.max(1, size), 100);
        var result = (actorId == null && (action == null || action.isBlank())
                && (targetType == null || targetType.isBlank()) && from == null && to == null)
                ? auditLogRepository.findAllByOrderByOccurredAtDesc(PageRequest.of(pageNumber - 1, pageSize))
                : auditLogRepository.findFiltered(actorId,
                action == null || action.isBlank() ? null : action,
                targetType == null || targetType.isBlank() ? null : targetType,
                from, to, PageRequest.of(pageNumber - 1, pageSize));
        List<AuditLogDto> items = result.getContent().stream()
                .map(a -> new AuditLogDto(a.getId(), a.getActorId(), a.getActionType(), a.getTargetType(),
                        a.getTargetId(), a.getDetailJson(), a.getIp(), a.getOccurredAt()))
                .toList();
        return new PageResult<>(items, result.getTotalElements(), pageNumber, pageSize, result.hasNext());
    }
}