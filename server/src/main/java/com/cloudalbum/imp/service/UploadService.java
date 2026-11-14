package com.cloudalbum.imp.service;

import com.cloudalbum.acc.service.QuotaService;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.event.AssetIndexedEvent;
import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.common.util.HashUtil;
import com.cloudalbum.common.util.PathGuard;
import com.cloudalbum.imp.api.UploadDtos;
import com.cloudalbum.imp.domain.UploadSession;
import com.cloudalbum.imp.repository.UploadSessionRepository;
import com.cloudalbum.indexing.metadata.MediaInspector;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetPath;
import com.cloudalbum.library.domain.AssetStatus;
import com.cloudalbum.library.domain.Library;
import com.cloudalbum.library.domain.LibraryBackend;
import com.cloudalbum.library.repository.AssetPathRepository;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.LibraryBackendRepository;
import com.cloudalbum.library.service.LibraryService;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageEntry;
import com.cloudalbum.storage.spi.WriteMode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 分片上传：临时区落盘、乱序幂等、断点续传、合并校验后原子落位并建索引。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadService {

    private static final int DEFAULT_CHUNK = 8 * 1024 * 1024;
    private static final Duration TTL = Duration.ofHours(24);
    private static final int MAX_INGEST = 1_000;

    private final UploadSessionRepository sessionRepository;
    private final LibraryService libraryService;
    private final LibraryBackendRepository libraryBackendRepository;
    private final BackendService backendService;
    private final AdapterFactory adapterFactory;
    private final AssetRepository assetRepository;
    private final AssetPathRepository assetPathRepository;
    private final MediaInspector mediaInspector;
    private final QuotaService quotaService;
    private final TaskSubmitter taskSubmitter;
    private final com.cloudalbum.acc.service.PermissionService permissionService;
    private final ApplicationEventPublisher events;
    private final AppProperties props;

    @Transactional
    public UploadDtos.CreateUploadResponse create(Long userId, UploadDtos.CreateUploadRequest request) {
        return create(userId, request, false);
    }

    @Transactional
    public UploadDtos.CreateUploadResponse create(Long userId, UploadDtos.CreateUploadRequest request,
                                                  boolean pendingReview) {
        Library library = libraryService.getEntity(request.libraryId());
        permissionService.assertLibraryForUser(userId, library.getId(), "UPLOAD");
        requireMount(library.getId(), request.backendId());
        StorageBackend backend = backendService.getEntity(request.backendId());
        StorageAdapter adapter = adapterFactory.get(backend);
        if (!adapter.capabilities().canWrite()) {
            throw new BizException(ErrorCode.IMP_007);
        }
        long max = props.getLibrary().getMaxFileBytes();
        if (request.sizeBytes() == null || request.sizeBytes() <= 0) {
            throw new BizException(ErrorCode.COM_002, "sizeBytes 必须为正数");
        }
        if (request.sizeBytes() > max) {
            throw new BizException(ErrorCode.IMP_001);
        }
        if (!mediaInspector.isAllowed(request.fileName())) {
            throw new BizException(ErrorCode.IMP_005);
        }
        quotaService.assertWithinQuota(userId, 1, request.sizeBytes());

        // 秒传：同库同哈希命中且目标后端可写
        if (request.sha256() != null && !request.sha256().isBlank()) {
            Asset existing = assetRepository
                    .findByLibraryIdAndContentHashAndStatus(library.getId(), request.sha256(), AssetStatus.ACTIVE)
                    .stream().findFirst().orElse(null);
            if (existing != null) {
                return new UploadDtos.CreateUploadResponse(true, null, 0, 0, null, existing.getId());
            }
        }

        String targetPath = normalizePath(request.targetPath());
        UploadSession session = new UploadSession();
        session.setId("u_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        session.setUserId(userId);
        session.setLibraryId(library.getId());
        session.setBackendId(backend.getId());
        session.setTargetPath(targetPath);
        session.setFileName(request.fileName().trim());
        session.setSizeBytes(request.sizeBytes());
        session.setSha256(request.sha256());
        session.setChunkSize(DEFAULT_CHUNK);
        int chunks = (int) Math.ceil((double) request.sizeBytes() / DEFAULT_CHUNK);
        session.setChunkTotal(Math.max(chunks, 1));
        session.setReceivedBitmap("0".repeat(session.getChunkTotal()));
        session.setStatus("OPEN");
        session.setPendingReview(pendingReview);
        session.setExpiresAt(Instant.now().plus(TTL));
        sessionRepository.save(session);
        events.publishEvent(AuditEvent.of(userId, "UPLOAD_CREATE", "UPLOAD", null));
        return new UploadDtos.CreateUploadResponse(false, session.getId(), session.getChunkSize(),
                session.getChunkTotal(), session.getExpiresAt(), null);
    }

    @Transactional
    public void putChunk(Long userId, String uploadId, int index, InputStream body) {
        UploadSession session = open(userId, uploadId);
        if (index < 0 || index >= session.getChunkTotal()) {
            throw new BizException(ErrorCode.IMP_008, "分片序号越界");
        }
        Path dir = chunkDir(uploadId);
        try {
            Files.createDirectories(dir);
            Path part = dir.resolve(index + ".part");
            Path tmp = dir.resolve(index + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                body.transferTo(out);
            }
            Files.move(tmp, part, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new BizException(ErrorCode.COM_009, "分片写入失败");
        }
        if (index < session.getReceivedBitmap().length()) {
            StringBuilder bitmap = new StringBuilder(session.getReceivedBitmap());
            bitmap.setCharAt(index, '1');
            session.setReceivedBitmap(bitmap.toString());
            sessionRepository.save(session);
        }
    }

    public UploadDtos.ResumeResponse resume(Long userId, String uploadId) {
        UploadSession session = open(userId, uploadId);
        List<Integer> received = received(session);
        List<Integer> missing = new ArrayList<>();
        for (int i = 0; i < session.getChunkTotal(); i++) {
            if (!received.contains(i)) {
                missing.add(i);
            }
        }
        return new UploadDtos.ResumeResponse(session.getId(), received, missing, session.getChunkSize(),
                session.getExpiresAt());
    }

    public UploadDtos.UploadStatus status(Long userId, String uploadId) {
        UploadSession session = open(userId, uploadId);
        List<Integer> received = received(session);
        double progress = session.getChunkTotal() == 0 ? 0
                : Math.round(received.size() * 10000.0 / session.getChunkTotal()) / 100.0;
        return new UploadDtos.UploadStatus(session.getId(), session.getFileName(), session.getSizeBytes(),
                received, progress, session.getStatus(), session.getExpiresAt());
    }

    @Transactional
    public UploadDtos.CompleteResponse complete(Long userId, String uploadId, String declaredSha) {
        UploadSession session = sessionRepository.findById(uploadId)
                .orElseThrow(() -> new BizException(ErrorCode.IMP_002));
        if (!session.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.IMP_002);
        }
        if ("DONE".equals(session.getStatus())) {
            throw new BizException(ErrorCode.IMP_006);
        }
        if ("CANCELLED".equals(session.getStatus()) || "EXPIRED".equals(session.getStatus())
                || session.getExpiresAt().isBefore(Instant.now())) {
            throw new BizException(ErrorCode.IMP_002);
        }
        List<Integer> received = received(session);
        if (received.size() < session.getChunkTotal()) {
            throw new BizException(ErrorCode.IMP_003, "缺失分片：" + (session.getChunkTotal() - received.size()) + " 个");
        }
        Path merged = null;
        String hash;
        try {
            merged = chunkDir(uploadId).resolve("merged.tmp");
            try (OutputStream out = Files.newOutputStream(merged)) {
                for (int i = 0; i < session.getChunkTotal(); i++) {
                    Path part = chunkDir(uploadId).resolve(i + ".part");
                    if (!Files.exists(part)) {
                        throw new BizException(ErrorCode.IMP_003);
                    }
                    Files.copy(part, out);
                }
            }
            try (InputStream in = Files.newInputStream(merged)) {
                hash = HashUtil.sha256(in);
            }
        } catch (IOException e) {
            throw new BizException(ErrorCode.COM_009, "合并分片失败");
        }
        String expected = declaredSha != null && !declaredSha.isBlank() ? declaredSha : session.getSha256();
        if (expected != null && !expected.isBlank() && !expected.equalsIgnoreCase(hash)) {
            throw new BizException(ErrorCode.IMP_004);
        }

        StorageBackend backend = backendService.getEntity(session.getBackendId());
        StorageAdapter adapter = adapterFactory.get(backend);
        String finalPath = resolveTarget(adapter, session.getTargetPath(), session.getFileName());
        MediaInspector.ImageMeta meta = MediaInspector.ImageMeta.unavailable();
        try (InputStream in = Files.newInputStream(merged)) {
            if (!mediaInspector.isVideo(session.getFileName())) {
                meta = mediaInspector.inspect(in);
            }
        } catch (Exception e) {
            log.debug("upload inspect failed: {}", e.getMessage());
        }
        try (InputStream in = Files.newInputStream(merged);
             OutputStream out = adapter.openWrite(finalPath, WriteMode.CREATE)) {
            in.transferTo(out);
        } catch (IOException e) {
            throw new BizException(ErrorCode.COM_009, "写入存储失败");
        } finally {
            deleteChunks(uploadId);
        }

        Asset asset = assetRepository.findByBackendIdAndStorageKey(backend.getId(), finalPath).orElseGet(Asset::new);
        asset.setLibraryId(session.getLibraryId());
        asset.setBackendId(backend.getId());
        asset.setStorageKey(finalPath);
        asset.setFileName(fileNameOf(finalPath));
        asset.setMime(mediaInspector.mime(asset.getFileName()));
        asset.setSizeBytes(session.getSizeBytes());
        asset.setContentHash(hash);
        asset.setPhash(meta.phash());
        asset.setWidth(meta.width());
        asset.setHeight(meta.height());
        asset.setVideo(mediaInspector.isVideo(asset.getFileName()));
        if (asset.getTakenAt() == null) {
            asset.setTakenAt(Instant.now());
            asset.setTimeInferred(true);
        }
        asset.setStatus(AssetStatus.ACTIVE);
        asset.setMissCount(0);
        asset.setDeletedAt(null);
        asset = assetRepository.save(asset);

        AssetPath path = assetPathRepository.findByBackendIdAndStorageKey(backend.getId(), finalPath)
                .orElseGet(AssetPath::new);
        path.setAssetId(asset.getId());
        path.setBackendId(backend.getId());
        path.setStorageKey(finalPath);
        path.setRole("PRIMARY");
        path.setSizeBytes(asset.getSizeBytes());
        path.setContentHash(hash);
        assetPathRepository.save(path);

        session.setStatus("DONE");
        sessionRepository.save(session);
        TaskSubmitter.TaskRef task = taskSubmitter.submit(TaskSpec.of(TaskType.THUMBNAIL, session.getLibraryId(),
                backend.getId(), Map.of("assetId", asset.getId()), "thumb:" + asset.getId(), userId));
        events.publishEvent(AssetIndexedEvent.upsert(asset.getId(), asset.getLibraryId(), asset.getBackendId(),
                Instant.now(), Map.of("fileName", asset.getFileName(), "sizeBytes", asset.getSizeBytes())));
        events.publishEvent(AuditEvent.of(userId, "UPLOAD_COMPLETE", "ASSET", asset.getId()));
        return new UploadDtos.CompleteResponse(asset.getId(), task.taskId());
    }

    @Transactional
    public void cancel(Long userId, String uploadId) {
        UploadSession session = open(userId, uploadId);
        session.setStatus("CANCELLED");
        sessionRepository.save(session);
        deleteChunks(uploadId);
    }

    /** 客户端本地备份登记：只登记路径并触发索引，不复制文件。 */
    @Transactional
    public UploadDtos.IngestResponse ingest(Long userId, UploadDtos.IngestRequest request) {
        Library library = libraryService.getEntity(request.libraryId());
        permissionService.assertLibraryForUser(userId, library.getId(), "UPLOAD");
        requireMount(library.getId(), request.backendId());
        StorageBackend backend = backendService.getEntity(request.backendId());
        StorageAdapter adapter = adapterFactory.get(backend);
        List<String> paths = request.paths() == null ? List.of() : request.paths();
        if (paths.size() > MAX_INGEST) {
            throw new BizException(ErrorCode.COM_002, "单次登记不超过 " + MAX_INGEST + " 条");
        }
        int accepted = 0;
        List<String> rejected = new ArrayList<>();
        for (String raw : paths) {
            String path;
            try {
                path = normalizeIngestPath(raw, backend);
            } catch (Exception e) {
                rejected.add(raw);
                continue;
            }
            StorageEntry entry;
            try {
                entry = adapter.stat(path);
            } catch (Exception e) {
                rejected.add(raw);
                continue;
            }
            if (entry.directory() || !mediaInspector.isAllowed(entry.name())) {
                rejected.add(raw);
                continue;
            }
            String hash = null;
            MediaInspector.ImageMeta meta = MediaInspector.ImageMeta.unavailable();
            try (InputStream in = adapter.openRead(path, null)) {
                hash = HashUtil.sha256(in);
            } catch (Exception e) {
                rejected.add(raw);
                continue;
            }
            if (!mediaInspector.isVideo(entry.name())) {
                try (InputStream in = adapter.openRead(path, null)) {
                    meta = mediaInspector.inspect(in);
                } catch (Exception ignored) {
                    // 解码失败保留占位元数据
                }
            }
            Asset asset = assetRepository.findByBackendIdAndStorageKey(backend.getId(), path).orElseGet(Asset::new);
            asset.setLibraryId(library.getId());
            asset.setBackendId(backend.getId());
            asset.setStorageKey(path);
            asset.setFileName(entry.name());
            asset.setMime(mediaInspector.mime(entry.name()));
            asset.setSizeBytes(entry.size());
            asset.setSourceMtime(entry.lastModified());
            asset.setContentHash(hash);
            asset.setPhash(meta.phash());
            asset.setWidth(meta.width());
            asset.setHeight(meta.height());
            asset.setVideo(mediaInspector.isVideo(entry.name()));
            if (asset.getTakenAt() == null) {
                asset.setTakenAt(entry.lastModified() == null ? Instant.now() : entry.lastModified());
                asset.setTimeInferred(true);
            }
            asset.setStatus(AssetStatus.ACTIVE);
            asset = assetRepository.save(asset);
            quotaService.assertWithinQuota(userId, 1, asset.getSizeBytes());
            events.publishEvent(AssetIndexedEvent.upsert(asset.getId(), library.getId(), backend.getId(),
                    Instant.now(), Map.of("fileName", asset.getFileName())));
            accepted++;
        }
        TaskSubmitter.TaskRef task = taskSubmitter.submit(TaskSpec.of(TaskType.SCAN, library.getId(),
                backend.getId(), Map.of("mode", "INGEST"), "ingest:" + library.getId() + ":" + Instant.now().toEpochMilli(),
                userId));
        return new UploadDtos.IngestResponse(accepted, paths.size() - accepted, task.taskId(), rejected);
    }

    public void cleanupExpired() {
        for (UploadSession session : sessionRepository.findByStatusAndExpiresAtBefore("OPEN", Instant.now())) {
            session.setStatus("EXPIRED");
            sessionRepository.save(session);
            deleteChunks(session.getId());
        }
    }

    private UploadSession open(Long userId, String uploadId) {
        UploadSession session = sessionRepository.findById(uploadId)
                .orElseThrow(() -> new BizException(ErrorCode.IMP_002));
        if (!session.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.IMP_002);
        }
        if (!"OPEN".equals(session.getStatus()) || session.getExpiresAt().isBefore(Instant.now())) {
            throw new BizException(ErrorCode.IMP_002);
        }
        return session;
    }

    private void requireMount(Long libraryId, Long backendId) {
        LibraryBackend mount = libraryBackendRepository.findByLibraryIdAndBackendId(libraryId, backendId)
                .orElseThrow(() -> new BizException(ErrorCode.LIB_006));
        if (!mount.isEnabled()) {
            throw new BizException(ErrorCode.LIB_006);
        }
    }

    private List<Integer> received(UploadSession session) {
        List<Integer> list = new ArrayList<>();
        String bitmap = session.getReceivedBitmap();
        for (int i = 0; bitmap != null && i < bitmap.length(); i++) {
            if (bitmap.charAt(i) == '1') {
                list.add(i);
            }
        }
        return list;
    }

    private Path chunkDir(String uploadId) {
        return Path.of(props.getUploadDir()).toAbsolutePath().normalize().resolve(uploadId);
    }

    private void deleteChunks(String uploadId) {
        Path dir = chunkDir(uploadId);
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // 清理失败由定时任务兜底
                }
            });
        } catch (IOException e) {
            log.debug("cleanup upload {} failed: {}", uploadId, e.getMessage());
        }
    }

    private String resolveTarget(StorageAdapter adapter, String dir, String fileName) {
        String base = normalizePath(dir);
        String candidate = (base.isEmpty() ? "" : base + "/") + fileName;
        String name = fileName;
        int counter = 1;
        while (exists(adapter, candidate)) {
            int dot = fileName.lastIndexOf('.');
            String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
            String ext = dot > 0 ? fileName.substring(dot) : "";
            name = stem + " (" + counter++ + ")" + ext;
            candidate = (base.isEmpty() ? "" : base + "/") + name;
            if (counter > 999) {
                throw new BizException(ErrorCode.IMP_009);
            }
        }
        return candidate;
    }

    private boolean exists(StorageAdapter adapter, String path) {
        try {
            adapter.stat(path);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String normalizePath(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        try {
            return PathGuard.normalize(raw.replace('\\', '/'));
        } catch (Exception e) {
            throw new BizException(ErrorCode.IMP_008);
        }
    }

    private String fileNameOf(String path) {
        int idx = path.lastIndexOf('/');
        return idx < 0 ? path : path.substring(idx + 1);
    }

    /** 兼容桌面端传入的绝对路径：位于后端根目录下时转换为相对 storage_key。 */
    private String normalizeIngestPath(String raw, StorageBackend backend) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("empty path");
        }
        try {
            java.nio.file.Path rawPath = java.nio.file.Path.of(value);
            java.nio.file.Path root = java.nio.file.Path.of(backend.getRootPath()).toAbsolutePath().normalize();
            if (rawPath.isAbsolute()) {
                java.nio.file.Path absolute = rawPath.toAbsolutePath().normalize();
                if (!absolute.startsWith(root)) {
                    throw new IllegalArgumentException("path escapes backend root");
                }
                value = root.relativize(absolute).toString().replace('\\', '/');
            }
        } catch (java.nio.file.InvalidPathException e) {
            throw new IllegalArgumentException("invalid path");
        }
        return PathGuard.normalize(value);
    }

    /** 上传格式化（媒体库落位模板的简化实现）。 */
    public String templatePath(String pattern, Instant takenAt, String camera, String fileName) {
        String value = pattern == null || pattern.isBlank() ? "{yyyy}/{MM}/{name}" : pattern;
        java.time.ZonedDateTime time = java.time.ZonedDateTime.ofInstant(
                takenAt == null ? Instant.now() : takenAt, java.time.ZoneOffset.UTC);
        return value.replace("{yyyy}", String.valueOf(time.getYear()))
                .replace("{MM}", String.format("%02d", time.getMonthValue()))
                .replace("{camera}", camera == null ? "unknown" : camera.replaceAll("[\\\\/:*?\"<>|]", "_"))
                .replace("{name}", fileName == null ? "file" : fileName)
                .toLowerCase(Locale.ROOT);
    }
}