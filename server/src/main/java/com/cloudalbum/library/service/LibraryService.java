package com.cloudalbum.library.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.library.api.CreateLibraryRequest;
import com.cloudalbum.library.api.LibraryDto;
import com.cloudalbum.library.api.LibraryStatsDto;
import com.cloudalbum.library.api.MountBackendRequest;
import com.cloudalbum.library.api.UpdateLibraryRequest;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.domain.LibraryBackend;
import com.cloudalbum.library.domain.ScanState;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.LibraryBackendRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.storage.service.BackendService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LibraryService {

    private final LibraryRepository libraryRepository;
    private final LibraryBackendRepository libraryBackendRepository;
    private final AssetRepository assetRepository;
    private final BackendService backendService;
    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;
    private final ApplicationEventPublisher events;
    private final LibraryAccessGuard accessGuard;

    /** 任务终态之外的活跃状态；命中这些状态时库才应保持 SCANNING。 */
    private static final java.util.Set<String> ACTIVE_TASK_STATUSES =
            java.util.Set.of("QUEUED", "RUNNING", "RESUMABLE");

    public List<LibraryDto> list() {
        return libraryRepository.findAllByOrderByIdAsc().stream().map(this::toDto).toList();
    }

    public Library getEntity(Long id) {
        return libraryRepository.findById(id).orElseThrow(() -> new BizException(ErrorCode.LIB_001));
    }

    public LibraryDto get(Long id) {
        return toDto(getEntity(id));
    }

    @Transactional
    public LibraryDto create(CreateLibraryRequest request, Long ownerId) {
        Library library = new Library();
        library.setName(request.name().trim());
        library.setOwnerId(ownerId);
        library.setDescription(request.description());
        if (request.timezone() != null && !request.timezone().isBlank()) {
            try {
                ZoneId.of(request.timezone());
            } catch (Exception e) {
                throw new BizException(ErrorCode.COM_002, "时区非法");
            }
            library.setTimezone(request.timezone());
        }
        library = libraryRepository.save(library);
        if (request.backendIds() != null) {
            for (Long backendId : request.backendIds()) {
                mountInternal(library.getId(), backendId, true);
            }
        }
        events.publishEvent(AuditEvent.of(ownerId, "LIBRARY_CREATE", "LIBRARY", library.getId()));
        return toDto(library);
    }

    @Transactional
    public LibraryDto update(Long id, UpdateLibraryRequest request, Long actorId) {
        accessGuard.assertLibrary(actorId, id, "EDIT");
        Library library = getEntity(id);
        if (request.name() != null && !request.name().isBlank()) {
            library.setName(request.name().trim());
        }
        if (request.description() != null) {
            library.setDescription(request.description());
        }
        if (request.coverAssetId() != null) {
            library.setCoverAssetId(request.coverAssetId());
        }
        if (request.timezone() != null && !request.timezone().isBlank()) {
            try {
                ZoneId.of(request.timezone());
            } catch (Exception e) {
                throw new BizException(ErrorCode.COM_002, "时区非法");
            }
            library.setTimezone(request.timezone());
        }
        libraryRepository.save(library);
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_UPDATE", "LIBRARY", id));
        return toDto(library);
    }

    @Transactional
    public void delete(Long id, Long actorId) {
        accessGuard.assertLibrary(actorId, id, "MANAGE");
        Library library = getEntity(id);
        // 仅删索引与派生件；原件不受影响（产品原则 1）。
        libraryRepository.delete(library);
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_DELETE", "LIBRARY", id));
    }

    @Transactional
    public LibraryDto mount(Long libraryId, MountBackendRequest request, Long actorId) {
        accessGuard.assertLibrary(actorId, libraryId, "EDIT");
        getEntity(libraryId);
        mountInternal(libraryId, request.backendId(),
                request.includeSubdir() == null || request.includeSubdir());
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_MOUNT", "LIBRARY", libraryId));
        return toDto(getEntity(libraryId));
    }

    @Transactional
    public void unmount(Long libraryId, Long backendId, Long actorId) {
        accessGuard.assertLibrary(actorId, libraryId, "EDIT");
        getEntity(libraryId);
        unmountInternal(libraryId, backendId);
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_UNMOUNT", "LIBRARY", libraryId));
    }

    /**
     * 整体设置挂载集合（保存语义）：目标集合新增的挂载，缺失的卸载。
     * 前端弹窗勾选后一次提交，避免逐个挂载/卸载产生的中间态。
     */
    @Transactional
    public LibraryDto setMounts(Long libraryId, List<Long> backendIds, Long actorId) {
        accessGuard.assertLibrary(actorId, libraryId, "EDIT");
        getEntity(libraryId);
        LinkedHashSet<Long> desired = new LinkedHashSet<>();
        if (backendIds != null) {
            backendIds.stream().filter(java.util.Objects::nonNull).forEach(desired::add);
        }
        Map<Long, LibraryBackend> current = libraryBackendRepository.findByLibraryId(libraryId).stream()
                .collect(Collectors.toMap(LibraryBackend::getBackendId, item -> item, (left, right) -> left));
        for (Long backendId : current.keySet()) {
            if (!desired.contains(backendId)) {
                unmountInternal(libraryId, backendId);
            }
        }
        for (Long backendId : desired) {
            LibraryBackend existing = current.get(backendId);
            if (existing == null) {
                mountInternal(libraryId, backendId, true);
            } else if (!existing.isEnabled()) {
                existing.setEnabled(true);
                libraryBackendRepository.save(existing);
            }
        }
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_MOUNT_SET", "LIBRARY", libraryId));
        return toDto(getEntity(libraryId));
    }

    private void unmountInternal(Long libraryId, Long backendId) {
        if (!libraryBackendRepository.existsByLibraryIdAndBackendId(libraryId, backendId)) {
            throw new BizException(ErrorCode.LIB_006);
        }
        libraryBackendRepository.deleteByLibraryIdAndBackendId(libraryId, backendId);
        libraryBackendRepository.flush();
        List<Asset> assets = assetRepository.findByBackendIdAndStatus(backendId, AssetStatus.ACTIVE).stream()
                .filter(a -> a.getLibraryId().equals(libraryId))
                .toList();
        assets.forEach(Asset::markMissing);
        assetRepository.saveAll(assets);
    }

    public LibraryStatsDto stats(Long libraryId) {
        Library library = getEntity(libraryId);
        long images = assetRepository.countByLibraryIdAndStatusAndVideo(libraryId, AssetStatus.ACTIVE, false);
        long videos = assetRepository.countByLibraryIdAndStatusAndVideo(libraryId, AssetStatus.ACTIVE, true);
        long bytes = assetRepository.sumSizeBytes(libraryId, AssetStatus.ACTIVE);
        return new LibraryStatsDto(images + videos, bytes, images, videos,
                library.getScanState().name(), library.getLastScanAt());
    }

    @Transactional
    public TaskSubmitter.TaskRef scan(Long libraryId, String mode, String idempotencyKey, Long actorId) {
        accessGuard.assertLibrary(actorId, libraryId, "EDIT");
        Library library = getEntity(libraryId);
        if (library.getAssetCount() >= 50_000) {
            throw new BizException(ErrorCode.LIB_009);
        }
        TaskSubmitter submitter = taskSubmitterProvider.getObject();
        if (library.getScanState() == ScanState.SCANNING && !submitter.hasActiveTask(libraryId, TaskType.SCAN)) {
            // 陈旧 SCANNING（任务已结束或丢失）：先自校准，避免库永久卡在扫描中
            library.setScanState(ScanState.IDLE);
        }
        if (library.getScanState() == ScanState.SCANNING) {
            throw new BizException(ErrorCode.SYS_003, "该媒体库正在扫描");
        }
        library.setScanState(ScanState.SCANNING);
        libraryRepository.save(library);

        String scanMode = mode == null || mode.isBlank() ? "INCREMENTAL" : mode.toUpperCase();
        String key = (idempotencyKey == null || idempotencyKey.isBlank())
                ? "scan:" + libraryId + ":" + scanMode + ":"
                + DateTimeFormatter.ofPattern("yyyyMMddHH").format(java.time.LocalDateTime.now())
                : idempotencyKey;
        TaskSubmitter.TaskRef ref = submitter.submit(TaskSpec.of(TaskType.SCAN, libraryId, null,
                Map.of("mode", scanMode), key, actorId));
        if (!ACTIVE_TASK_STATUSES.contains(ref.status())) {
            // 幂等键命中已结束的任务：按任务终态校准库状态，避免库停在 SCANNING
            library.setScanState("FAILED".equals(ref.status()) ? ScanState.ERROR : ScanState.IDLE);
            if (library.getLastScanAt() == null) {
                library.setLastScanAt(Instant.now());
            }
            libraryRepository.save(library);
        }
        events.publishEvent(AuditEvent.of(actorId, "LIBRARY_SCAN", "LIBRARY", libraryId));
        return ref;
    }

    @Transactional
    public void updateScanState(Long libraryId, ScanState state, Long assetCount, Long totalBytes) {
        Library library = libraryRepository.findById(libraryId).orElse(null);
        if (library == null) {
            return;
        }
        library.setScanState(state);
        if (state == ScanState.IDLE) {
            library.setLastScanAt(Instant.now());
        }
        if (assetCount != null) {
            library.setAssetCount(assetCount);
        }
        if (totalBytes != null) {
            library.setTotalBytes(totalBytes);
        }
        libraryRepository.save(library);
    }

    public LibraryDto toDto(Library library) {
        String cover = library.getCoverAssetId() == null ? null
                : "/api/v1/assets/" + library.getCoverAssetId() + "/thumb?size=s";
        return new LibraryDto(library.getId(), library.getName(), library.getOwnerId(), library.getDescription(),
                library.getAssetCount(), library.getTotalBytes(), library.getScanState().name(),
                library.getLastScanAt(), cover, library.getTimezone(), library.getDedupMode(),
                mountDtos(library.getId()));
    }

    /** 挂载的存储后端与挂载目录；后端已被删除时跳过，避免单个脏挂载拖垮列表。 */
    private List<LibraryDto.MountedBackend> mountDtos(Long libraryId) {
        return libraryBackendRepository.findByLibraryId(libraryId).stream().map(mount -> {
            try {
                var backend = backendService.getEntity(mount.getBackendId());
                return new LibraryDto.MountedBackend(backend.getId(), backend.getName(), backend.getProtocol(),
                        backend.getRootPath(), mount.isIncludeSubdir(), mount.isEnabled());
            } catch (RuntimeException e) {
                return null;
            }
        }).filter(java.util.Objects::nonNull).toList();
    }

    private LibraryBackend mountInternal(Long libraryId, Long backendId, boolean includeSubdir) {
        if (backendId == null) {
            throw new BizException(ErrorCode.COM_002, "backendId 不能为空");
        }
        backendService.getEntity(backendId);
        if (libraryBackendRepository.existsByLibraryIdAndBackendId(libraryId, backendId)) {
            throw new BizException(ErrorCode.LIB_005);
        }
        LibraryBackend mount = new LibraryBackend();
        mount.setLibraryId(libraryId);
        mount.setBackendId(backendId);
        mount.setIncludeSubdir(includeSubdir);
        return libraryBackendRepository.save(mount);
    }
}