package com.cloudalbum.system.bootstrap;

import com.cloudalbum.acc.domain.AppUser;
import com.cloudalbum.acc.domain.Role;
import com.cloudalbum.acc.repository.AppUserRepository;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.library.api.CreateLibraryRequest;
import com.cloudalbum.library.api.LibraryDto;
import com.cloudalbum.library.api.LibraryStatsDto;
import com.cloudalbum.library.api.MountBackendRequest;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.repository.LibraryBackendRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import com.cloudalbum.library.service.LibraryService;
import com.cloudalbum.organize.api.OrgDtos;
import com.cloudalbum.organize.domain.Album;
import com.cloudalbum.organize.repository.AlbumRepository;
import com.cloudalbum.organize.service.AlbumService;
import com.cloudalbum.storage.api.CreateBackendRequest;
import com.cloudalbum.storage.api.StorageBackendDto;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.repository.StorageBackendRepository;
import com.cloudalbum.storage.service.BackendService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 启动期本地库引导：后端 → 库 → 挂载 → 默认相册（SMART 空规则）→ 条件扫描。
 * 语义幂等、失败逆序补偿；不新增端点/表，不影响启动（failFast=false）。
 */
@Slf4j
@Component
@Order(800)
@RequiredArgsConstructor
public class LocalLibraryBootstrap implements ApplicationRunner {

    private static final ReentrantLock LOCK = new ReentrantLock();

    private final AppProperties props;
    private final LocalLibraryPathPolicy pathPolicy;
    private final BootstrapOutcomeRegistry registry;
    private final LibraryRepository libraryRepository;
    private final LibraryBackendRepository libraryBackendRepository;
    private final AlbumRepository albumRepository;
    private final AppUserRepository appUserRepository;
    private final StorageBackendRepository storageBackendRepository;
    private final BackendService backendService;
    private final LibraryService libraryService;
    private final AlbumService albumService;

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Bootstrap.Library config = props.getBootstrap().getLibrary();
        if (!config.isEnabled()) {
            registry.update(outcome("SKIPPED", "SKIPPED_DISABLED", "UNKNOWN", null, null, null,
                    Map.of(), new BootstrapOutcome.ScanInfo(false, null, "disabled"), List.of(), 0));
            return;
        }
        if (!LOCK.tryLock()) {
            registry.update(outcome("BUSY", "BUSY", "UNKNOWN", null, null, null,
                    Map.of(), new BootstrapOutcome.ScanInfo(false, null, "busy"), List.of(), 0));
            return;
        }
        long started = System.currentTimeMillis();
        AppUser owner = null;
        try {
            PathVerdict verdict = pathPolicy.validate(config.getPath());
            if (!verdict.ok()) {
                registry.update(outcome("SKIPPED", verdict.reasonCode(), verdict.state(), null, null, null,
                        Map.of(), new BootstrapOutcome.ScanInfo(false, null, verdict.reasonCode()), List.of(),
                        System.currentTimeMillis() - started));
                log.info("local-library bootstrap state=SKIPPED reason={} root={}",
                        verdict.reasonCode(), LibraryRootAlias.describe(verdict.state()));
                return;
            }

            owner = resolveOwner(config).orElse(null);
            if (owner == null) {
                registry.update(outcome("FAILED", "NO_OWNER", verdict.state(), null, null, null, Map.of(),
                        new BootstrapOutcome.ScanInfo(false, null, "no-owner"), List.of(),
                        System.currentTimeMillis() - started));
                log.warn("local-library bootstrap state=FAILED reason=NO_OWNER root={}",
                        LibraryRootAlias.describe(verdict.state()));
                return;
            }

            List<String> created = new ArrayList<>();
            List<String> compensationFailed = new ArrayList<>();
            AtomicBoolean albumConflict = new AtomicBoolean(false);

            StorageBackend backend = ensureBackend(config, verdict.normalized(), owner, created);
            Library library = ensureLibrary(config, backend, owner, created);
            ensureMount(config, backend, library, owner, created);
            Album album = ensureAlbum(config, library, owner, created, albumConflict);
            BootstrapOutcome.ScanInfo scan = ensureScan(config, library, owner);

            Map<String, Long> counts = new LinkedHashMap<>();
            counts.put("backends", 1L);
            counts.put("libraries", 1L);
            counts.put("mounts", libraryBackendRepository.existsByLibraryIdAndBackendId(library.getId(), backend.getId())
                    ? 1L : 0L);
            counts.put("albums", albumRepository.findByLibraryIdAndNameIgnoreCase(library.getId(), config.getAlbumName())
                    .stream().filter(Album::isSmart).count());

            String state = albumConflict.get() ? "PARTIAL" : "OK";
            String reason = albumConflict.get() ? "ALBUM_NAME_CONFLICT" : null;
            registry.update(outcome(state, reason, verdict.state(), backend.getId(), library.getId(),
                    album == null ? null : album.getId(), counts, scan, compensationFailed,
                    System.currentTimeMillis() - started));
            log.info("local-library bootstrap state={} reason={} root={} backend={} library={} album={} counts={} scanSubmitted={}",
                    state, reason, LibraryRootAlias.describe(verdict.state()), backend.getId(), library.getId(),
                    album == null ? null : album.getId(), counts, scan.submitted());
        } catch (Exception e) {
            if (config.isFailFast()) {
                throw new IllegalStateException("local-library bootstrap failed", e);
            }
            registry.update(outcome("FAILED", "BOOTSTRAP_ERROR", "UNKNOWN", null, null, null, Map.of(),
                    new BootstrapOutcome.ScanInfo(false, null, "error"), List.of(),
                    System.currentTimeMillis() - started));
            log.warn("local-library bootstrap state=FAILED reason=BOOTSTRAP_ERROR; startup continues");
        } finally {
            LOCK.unlock();
        }
    }

    private Optional<AppUser> resolveOwner(AppProperties.Bootstrap.Library config) {
        if (config.getOwnerUsername() != null && !config.getOwnerUsername().isBlank()) {
            return appUserRepository.findByUsername(config.getOwnerUsername());
        }
        return appUserRepository.findByRoleOrderByIdAsc(Role.OWNER).stream().findFirst();
    }

    private StorageBackend ensureBackend(AppProperties.Bootstrap.Library config, Path real, AppUser owner,
                                         List<String> created) {
        for (StorageBackend backend : storageBackendRepository.findByProtocolOrderByIdAsc("local")) {
            if (sameRoot(backend.getRootPath(), real)) {
                return backend;
            }
        }
        StorageBackendDto dto = backendService.create(new CreateBackendRequest(
                config.getName() + "-存储", "local", real.toString(), config.isReadOnly(), Map.of()), owner.getId());
        created.add("BACKEND:" + dto.id());
        return backendService.getEntity(dto.id());
    }

    private Library ensureLibrary(AppProperties.Bootstrap.Library config, StorageBackend backend, AppUser owner,
                                  List<String> created) {
        Optional<Library> existing = libraryRepository
                .findFirstByNameAndOwnerIdOrderByIdAsc(config.getName(), owner.getId());
        if (existing.isPresent()) {
            return existing.get();
        }
        LibraryDto dto = libraryService.create(new CreateLibraryRequest(
                config.getName(), "本地下载图库（启动初始化）", "Asia/Shanghai", List.of(backend.getId())), owner.getId());
        created.add("LIBRARY:" + dto.id());
        return libraryService.getEntity(dto.id());
    }

    private void ensureMount(AppProperties.Bootstrap.Library config, StorageBackend backend, Library library,
                             AppUser owner, List<String> created) {
        if (libraryBackendRepository.existsByLibraryIdAndBackendId(library.getId(), backend.getId())) {
            return;
        }
        libraryService.mount(library.getId(),
                new MountBackendRequest(backend.getId(), config.isIncludeSubdir()), owner.getId());
        created.add("MOUNT:" + library.getId() + ":" + backend.getId());
    }

    private Album ensureAlbum(AppProperties.Bootstrap.Library config, Library library, AppUser owner,
                              List<String> created, AtomicBoolean conflict) {
        List<Album> albums = albumRepository.findByLibraryIdAndNameIgnoreCase(library.getId(), config.getAlbumName());
        Optional<Album> smart = albums.stream().filter(Album::isSmart).findFirst();
        if (smart.isPresent()) {
            return smart.get();
        }
        if (!albums.isEmpty()) {
            conflict.set(true);
            return albums.get(0);
        }
        OrgDtos.AlbumItem item = albumService.create(new OrgDtos.CreateAlbumRequest(
                config.getAlbumName(), library.getId(), "该媒体库全部资产（智能相册）", null, true, null, "SMART"),
                owner.getId());
        created.add("ALBUM:" + item.id());
        return albumService.getEntity(item.id());
    }

    private BootstrapOutcome.ScanInfo ensureScan(AppProperties.Bootstrap.Library config, Library library, AppUser owner) {
        LibraryStatsDto stats = libraryService.stats(library.getId());
        int threshold = Math.max(1, config.getScanBelowAssetCount());
        if (stats.assetCount() >= threshold && stats.lastScanAt() != null) {
            return new BootstrapOutcome.ScanInfo(false, null, "assets-present");
        }
        try {
            TaskSubmitter.TaskRef ref = libraryService.scan(library.getId(), "INCREMENTAL", null, owner.getId());
            return new BootstrapOutcome.ScanInfo(true, ref.taskId(), null);
        } catch (BizException e) {
            if (e.getErrorCode() == ErrorCode.SYS_003) {
                return new BootstrapOutcome.ScanInfo(false, null, "already-scanning");
            }
            return new BootstrapOutcome.ScanInfo(false, null, "scan-submit-failed");
        }
    }

    private static boolean sameRoot(String rootPath, Path real) {
        if (rootPath == null || rootPath.isBlank()) {
            return false;
        }
        try {
            return Path.of(rootPath).toAbsolutePath().normalize().toRealPath().equals(real);
        } catch (Exception e) {
            return false;
        }
    }

    private static BootstrapOutcome outcome(String state, String reason, String rootState, Long backendId,
                                            Long libraryId, Long albumId, Map<String, Long> counts,
                                            BootstrapOutcome.ScanInfo scan, List<String> compensationFailed,
                                            long elapsedMs) {
        return new BootstrapOutcome(state, reason, LibraryRootAlias.ALIAS, rootState, backendId, libraryId, albumId,
                counts, scan, compensationFailed, elapsedMs);
    }
}