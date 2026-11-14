package com.cloudalbum.storage.service;

import com.cloudalbum.storage.adapter.ftp.FtpStorageAdapter;
import com.cloudalbum.storage.adapter.local.LocalFileSystemAdapter;
import com.cloudalbum.storage.adapter.mock.MockStorageAdapter;
import com.cloudalbum.storage.adapter.s3.S3StorageAdapter;
import com.cloudalbum.storage.adapter.sftp.SftpStorageAdapter;
import com.cloudalbum.storage.adapter.smb.SmbStorageAdapter;
import com.cloudalbum.storage.adapter.support.AdapterConfig;
import com.cloudalbum.storage.adapter.webdav.WebDavStorageAdapter;
import com.cloudalbum.storage.domain.StorageBackend;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageErrorCode;
import com.cloudalbum.storage.spi.StorageException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 适配器工厂：新增协议只需新增实现 + 在此注册一行。
 */
@Component
@RequiredArgsConstructor
public class AdapterFactory {

    private final ConfigCryptoService crypto;
    private final ObjectMapper objectMapper;

    private final Cache<Long, StorageAdapter> cache = Caffeine.newBuilder()
            .maximumSize(50)
            .expireAfterAccess(Duration.ofMinutes(30))
            .build();

    public StorageAdapter get(StorageBackend backend) {
        Long id = backend.getId();
        if (id == null) {
            return build(backend);
        }
        return cache.get(id, key -> build(backend));
    }

    public void evict(Long backendId) {
        if (backendId == null) {
            return;
        }
        StorageAdapter adapter = cache.getIfPresent(backendId);
        if (adapter != null) {
            try {
                adapter.close();
            } catch (Exception ignored) {
            }
        }
        cache.invalidate(backendId);
    }

    private StorageAdapter build(StorageBackend backend) {
        String protocol = backend.getProtocol() == null ? "" : backend.getProtocol().toLowerCase(Locale.ROOT);
        AdapterConfig config = AdapterConfig.of(readConfig(backend.getConfigJson()));
        boolean readOnly = backend.isReadOnly();
        try {
            return switch (protocol) {
                case "local" -> new LocalFileSystemAdapter(backend.getRootPath(), readOnly);
                case "mock" -> new MockStorageAdapter();
                case "smb" -> new SmbStorageAdapter(backend.getRootPath(), config, readOnly);
                case "ftp" -> new FtpStorageAdapter(backend.getRootPath(), config, readOnly);
                case "sftp" -> new SftpStorageAdapter(backend.getRootPath(), config, readOnly);
                case "webdav" -> new WebDavStorageAdapter(backend.getRootPath(), config, readOnly);
                case "s3" -> new S3StorageAdapter(backend.getRootPath(), config, readOnly);
                default -> throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false,
                        "adapter not implemented: " + protocol);
            };
        } catch (StorageException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false,
                    "适配器初始化失败（" + protocol + "）：" + e.getMessage());
        }
    }

    private Map<String, Object> readConfig(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return Map.of();
        }
        try {
            String plain = crypto.decrypt(configJson);
            return objectMapper.readValue(plain, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }
}