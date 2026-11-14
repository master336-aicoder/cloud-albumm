package com.cloudalbum.storage.service;

import com.cloudalbum.common.event.AuditEvent;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.storage.api.BrowseItemDto;
import com.cloudalbum.storage.api.ConnectionTestDto;
import com.cloudalbum.storage.api.CreateBackendRequest;
import com.cloudalbum.storage.api.StorageBackendDto;
import com.cloudalbum.storage.api.UpdateBackendRequest;
import com.cloudalbum.storage.domain.BackendStatus;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.repository.StorageBackendRepository;
import com.cloudalbum.storage.spi.ConnectionTestResult;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class BackendService {

    private static final Set<String> SECRET_HINTS = Set.of("password", "secret", "accesskey", "secretkey", "token", "privatekey");
    private static final Set<String> SUPPORTED = Set.of("local", "mock", "smb", "ftp", "sftp", "webdav", "s3");

    private final StorageBackendRepository repository;
    private final AdapterFactory adapterFactory;
    private final ConfigCryptoService crypto;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;

    @PersistenceContext
    private EntityManager entityManager;

    public List<StorageBackendDto> list(String protocol) {
        List<StorageBackend> items = (protocol == null || protocol.isBlank())
                ? repository.findAllByOrderByIdAsc()
                : repository.findByProtocolOrderByIdAsc(protocol.toLowerCase(Locale.ROOT));
        return items.stream().map(this::toDto).toList();
    }

    public StorageBackend getEntity(Long id) {
        return repository.findById(id).orElseThrow(() -> new BizException(ErrorCode.STO_001));
    }

    @Transactional
    public StorageBackendDto create(CreateBackendRequest request, Long actorId) {
        String protocol = request.protocol().toLowerCase(Locale.ROOT);
        if (!SUPPORTED.contains(protocol)) {
            throw new BizException(ErrorCode.STO_005, "协议未实现：" + protocol);
        }
        Map<String, Object> config = request.config() == null ? Map.of() : request.config();
        validateRemoteConfig(protocol, request.rootPath(), config);
        StorageBackend backend = new StorageBackend();
        backend.setName(request.name().trim());
        backend.setProtocol(protocol);
        backend.setRootPath(request.rootPath());
        backend.setReadOnly(request.readOnly() == null || request.readOnly());
        backend.setConfigJson(crypto.encrypt(writeJson(config)));
        backend.setStatus(BackendStatus.UNKNOWN);
        backend = repository.save(backend);

        ConnectionTestDto test = runTest(backend);
        events.publishEvent(new AuditEvent(actorId, "STORAGE_CREATE", "STORAGE_BACKEND", backend.getId(),
                Map.of("protocol", protocol, "testOk", test.ok()), null));
        return toDto(backend);
    }

    @Transactional
    public StorageBackendDto update(Long id, UpdateBackendRequest request, Long actorId) {
        StorageBackend backend = getEntity(id);
        if (request.name() != null && !request.name().isBlank()) {
            backend.setName(request.name().trim());
        }
        if (request.protocol() != null) {
            String protocol = request.protocol().toLowerCase(Locale.ROOT);
            if (!SUPPORTED.contains(protocol)) {
                throw new BizException(ErrorCode.STO_005, "协议未实现：" + protocol);
            }
            backend.setProtocol(protocol);
        }
        if (request.rootPath() != null && !request.rootPath().isBlank()) {
            backend.setRootPath(request.rootPath());
        }
        if (request.readOnly() != null) {
            backend.setReadOnly(request.readOnly());
        }
        if (request.config() != null) {
            String protocol = request.protocol() == null ? backend.getProtocol() : request.protocol().toLowerCase(Locale.ROOT);
            String rootPath = request.rootPath() == null ? backend.getRootPath() : request.rootPath();
            // 掩码 "***" 表示前端未修改该密钥，保留原值；其余字段整体覆盖。
            Map<String, Object> merged = new LinkedHashMap<>(readMap(backend.getConfigJson()));
            request.config().forEach((key, value) -> {
                if (value != null && !"***".equals(String.valueOf(value))) {
                    merged.put(key, value);
                }
            });
            validateRemoteConfig(protocol, rootPath, merged);
            backend.setConfigJson(crypto.encrypt(writeJson(merged)));
            adapterFactory.evict(id);
        }
        backend = repository.save(backend);
        runTest(backend);
        events.publishEvent(AuditEvent.of(actorId, "STORAGE_UPDATE", "STORAGE_BACKEND", id));
        return toDto(backend);
    }

    @Transactional
    public void delete(Long id, Long actorId) {
        StorageBackend backend = getEntity(id);
        Number mounts = (Number) entityManager
                .createNativeQuery("select count(*) from library_backend where backend_id = :id")
                .setParameter("id", id)
                .getSingleResult();
        if (mounts.longValue() > 0) {
            throw new BizException(ErrorCode.STO_004, "该后端仍被 " + mounts.longValue() + " 个媒体库挂载");
        }
        adapterFactory.evict(id);
        repository.delete(backend);
        events.publishEvent(AuditEvent.of(actorId, "STORAGE_DELETE", "STORAGE_BACKEND", id));
    }

    @Transactional
    public ConnectionTestDto test(Long id) {
        return runTest(getEntity(id));
    }

    @Transactional
    public Map<String, Object> probe(Long id) {
        StorageBackend backend = getEntity(id);
        ConnectionTestDto test = runTest(backend);
        if (test.ok()) {
            try {
                StorageAdapter adapter = adapterFactory.get(backend);
                backend.setCapabilitiesJson(writeJson(capabilitiesToMap(adapter)));
                repository.save(backend);
            } catch (StorageException e) {
                log.warn("capability probe failed: {}", e.protocolDetail());
            }
        }
        return readMap(backend.getCapabilitiesJson());
    }

    public List<BrowseItemDto> browse(Long id, String path, int limit) {
        StorageBackend backend = getEntity(id);
        try {
            StorageAdapter adapter = adapterFactory.get(backend);
            return adapter.list(path, new ListOptions(Math.min(Math.max(limit, 1), 500), null, false)).stream()
                    .map(e -> new BrowseItemDto(e.path(), e.name(), e.directory(), e.size(), e.lastModified()))
                    .toList();
        } catch (StorageException e) {
            log.warn("browse failed backend={} path={} code={}", id, path, e.storageCode());
            throw e;
        }
    }

    public StorageBackendDto toDto(StorageBackend backend) {
        return new StorageBackendDto(backend.getId(), backend.getName(), backend.getProtocol(),
                backend.getRootPath(), backend.isReadOnly(),
                backend.getStatus() == null ? BackendStatus.UNKNOWN.name() : backend.getStatus().name(),
                backend.getLastCheckedAt(), backend.getLastError(),
                readMap(backend.getCapabilitiesJson()), maskedConfig(backend));
    }

    private void validateRemoteConfig(String protocol, String rootPath, Map<String, Object> config) {
        Map<String, Object> values = config == null ? Map.of() : config;
        String path = rootPath == null ? "" : rootPath;
        boolean urlRoot = path.startsWith("http://") || path.startsWith("https://");
        boolean smbRoot = path.startsWith("smb://");
        List<String> missing = new ArrayList<>();
        switch (protocol) {
            case "smb" -> {
                if (!smbRoot) {
                    if (!hasText(values, "host")) {
                        missing.add("host");
                    }
                    if (!hasText(values, "share")) {
                        missing.add("share");
                    }
                }
            }
            case "ftp" -> {
                if (!hasText(values, "host")) {
                    missing.add("host");
                }
            }
            case "sftp" -> {
                if (!hasText(values, "host")) {
                    missing.add("host");
                }
                if (!hasText(values, "username")) {
                    missing.add("username");
                }
            }
            case "webdav" -> {
                if (!urlRoot && !hasText(values, "url")) {
                    missing.add("url");
                }
            }
            case "s3" -> {
                if (!hasText(values, "bucket")) {
                    missing.add("bucket");
                }
            }
            default -> {
                // local / mock 无需远程连接参数
            }
        }
        if (!missing.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "存储配置缺少：" + String.join("、", missing));
        }
    }

    private boolean hasText(Map<String, Object> values, String key) {
        Object value = values.get(key);
        return value != null && !String.valueOf(value).isBlank();
    }

    private ConnectionTestDto runTest(StorageBackend backend) {
        long started = System.nanoTime();
        try {
            StorageAdapter adapter = adapterFactory.get(backend);
            ConnectionTestResult result = adapter.test();
            backend.setLastCheckedAt(Instant.now());
            if (result.ok()) {
                backend.setStatus(BackendStatus.ONLINE);
                backend.setLastError(null);
            } else {
                backend.setStatus("AUTH_FAILED".equals(result.code())
                        ? BackendStatus.AUTH_FAILED : BackendStatus.OFFLINE);
                backend.setLastError(truncate(result.message(), 500));
            }
            repository.save(backend);
            return new ConnectionTestDto(result.ok(), result.latencyMs(), result.code(), result.message());
        } catch (StorageException e) {
            backend.setLastCheckedAt(Instant.now());
            backend.setStatus(e.storageCode() == com.cloudalbum.storage.spi.StorageErrorCode.AUTH_FAILED
                    ? BackendStatus.AUTH_FAILED : BackendStatus.OFFLINE);
            backend.setLastError(truncate(e.getMessage(), 500));
            repository.save(backend);
            return new ConnectionTestDto(false, (System.nanoTime() - started) / 1_000_000,
                    e.storageCode().name(), e.getMessage());
        }
    }

    private Map<String, Object> maskedConfig(StorageBackend backend) {
        Map<String, Object> config = readMap(backend.getConfigJson());
        Map<String, Object> masked = new LinkedHashMap<>();
        config.forEach((key, value) -> {
            String lower = key.toLowerCase(Locale.ROOT);
            boolean secret = SECRET_HINTS.stream().anyMatch(lower::contains);
            masked.put(key, secret && value != null ? "***" : value);
        });
        return masked;
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            String plain = crypto.decrypt(json);
            return objectMapper.readValue(plain, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Object> capabilitiesToMap(StorageAdapter adapter) {
        var caps = adapter.capabilities();
        return Map.of(
                "canWrite", caps.canWrite(),
                "canMove", caps.canMove(),
                "canDelete", caps.canDelete(),
                "supportsRange", caps.supportsRange(),
                "supportsPagedList", caps.supportsPagedList(),
                "supportsMtime", caps.supportsMtime(),
                "supportsHash", caps.supportsHash(),
                "maxPathLength", caps.maxPathLength(),
                "recommendedConcurrency", caps.recommendedConcurrency());
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BizException(ErrorCode.COM_001, "配置 JSON 非法");
        }
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}