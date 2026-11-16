package com.cloudalbum.library.service;

import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.domain.ScanState;
import com.cloudalbum.library.repository.LibraryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 启动校准：库为 SCANNING 但已无 QUEUED/RUNNING/RESUMABLE 扫描任务时，重置为 IDLE。
 * 覆盖应用重启、任务表清理、任务丢失等导致的陈旧状态。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LibraryScanStateReconciler {

    private final LibraryRepository libraryRepository;
    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;

    @EventListener(ApplicationReadyEvent.class)
    public void reconcile() {
        TaskSubmitter submitter = taskSubmitterProvider.getObject();
        for (Library library : libraryRepository.findByScanState(ScanState.SCANNING)) {
            if (!submitter.hasActiveTask(library.getId(), TaskType.SCAN)) {
                library.setScanState(ScanState.IDLE);
                libraryRepository.save(library);
                log.warn("library scan state reconciled: libraryId={} SCANNING->IDLE (no active task)", library.getId());
            }
        }
    }
}