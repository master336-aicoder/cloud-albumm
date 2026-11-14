package com.cloudalbum.storage.adapter.support;

import com.cloudalbum.storage.spi.StorageErrorCode;
import com.cloudalbum.storage.spi.StorageException;

import java.util.Locale;
import java.util.Map;

/**
 * 存储配置读取工具：连接参数统一从 storage_backend.config_json 解析。
 */
public final class AdapterConfig {

    private final Map<String, Object> values;

    private AdapterConfig(Map<String, Object> values) {
        this.values = values == null ? Map.of() : values;
    }

    public static AdapterConfig of(Map<String, Object> values) {
        return new AdapterConfig(values);
    }

    public String str(String key) {
        Object value = values.get(key);
        return value == null ? null : String.valueOf(value).trim();
    }

    public String str(String key, String fallback) {
        String value = str(key);
        return value == null || value.isEmpty() ? fallback : value;
    }

    public int intVal(String key, int fallback) {
        String value = str(key);
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new StorageException(StorageErrorCode.PATH_INVALID, false, "配置项 " + key + " 不是合法整数");
        }
    }

    public boolean bool(String key, boolean fallback) {
        String value = str(key);
        if (value == null || value.isEmpty()) {
            return fallback;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true", "1", "yes", "on", "y" -> true;
            case "false", "0", "no", "off", "n" -> false;
            default -> fallback;
        };
    }

    public String required(String key) {
        String value = str(key);
        if (value == null || value.isEmpty()) {
            throw new StorageException(StorageErrorCode.AUTH_FAILED, false, "缺少必要配置：" + key);
        }
        return value;
    }
}