package com.cloudalbum.library.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskStatus;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.api.LibraryOpsDtos;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.system.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MaintenanceService {

    private final LibraryRepository libraryRepository;
    private final TaskSubmitter taskSubmitter;
    private final ApplicationEventPublisher events;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @Transactional
    public LibraryOpsDtos.MaintainResponse maintain(Long libraryId, String kind, Long actorId) {
        libraryRepository.findById(libraryId)
                .orElseThrow(() -> new BizException(ErrorCode.LIB_001));
        String normalized = kind == null || kind.isBlank() ? "" : kind.toUpperCase(Locale.ROOT);
        TaskType type = switch (normalized) {
            case "RESCAN" -> TaskType.SCAN;
            case "REINDEX" -> TaskType.REINDEX;
            case "REBUILD_THUMBS" -> TaskType.REBUILD_THUMBS;
            case "VERIFY_HASH" -> TaskType.VERIFY_HASH;
            default -> throw new BizException(ErrorCode.COM_002, "kind 非法");
        };
        boolean running = ((Number) entityManager.createNativeQuery(
                        "select count(*) from task where library_id = :libraryId and type = :type "
                                + "and status in ('QUEUED','RUNNING','RESUMABLE')")
                .setParameter("libraryId", libraryId)
                .setParameter("type", type.name())
                .getSingleResult()).longValue() > 0;
        if (running) {
            throw new BizException(ErrorCode.SYS_003);
        }
        TaskSubmitter.TaskRef ref = taskSubmitter.submit(TaskSpec.of(type, libraryId, null,
                Map.of("kind", normalized), "maintain:" + libraryId + ":" + normalized + ":" + System.currentTimeMillis(),
                actorId));
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_MAINTAIN", "LIBRARY", libraryId));
        return new LibraryOpsDtos.MaintainResponse(ref.taskId(), normalized, ref.status());
    }
}