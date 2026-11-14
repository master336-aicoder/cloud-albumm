package com.cloudalbum.system.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.system.api.ConfigItemDto;
import com.cloudalbum.system.domain.SysConfig;
import com.cloudalbum.system.repository.SysConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ConfigService {

    private static final Map<String, String> DEFAULTS = Map.ofEntries(
            Map.entry("app.instance.name", "CloudAlbum"),
            Map.entry("library.max-assets", "50000"),
            Map.entry("scan.batch-size", "200"),
            Map.entry("scan.concurrency", "4"),
            Map.entry("thumb.sizes", "s:320,m:800,l:1600"),
            Map.entry("thumb.quality", "78,82,85"),
            Map.entry("share.default.ttl.days", "7"),
            Map.entry("share.max.views.default", "0"),
            Map.entry("upload.chunk.size", "8388608"),
            Map.entry("cache.gc.retain.days", "30"),
            Map.entry("security.login.max.fail", "5"),
            Map.entry("security.session.idle.minutes", "120"),
            Map.entry("security.csrf.enabled", "true"),
            Map.entry("share.signed.ttl.sec", "300"),
            Map.entry("zip.max.bytes", "4294967296"),
            Map.entry("task.queue.capacity", "100000"),
            Map.entry("video.transcode.enabled", "true"));

    private final SysConfigRepository repository;

    public List<ConfigItemDto> list() {
        Map<String, ConfigItemDto> merged = new LinkedHashMap<>();
        DEFAULTS.forEach((key, value) -> merged.put(key, new ConfigItemDto(key, value, null)));
        repository.findAll().forEach(item ->
                merged.put(item.getConfigKey(), new ConfigItemDto(item.getConfigKey(), item.getConfigValue(), item.getUpdatedAt())));
        return new ArrayList<>(merged.values());
    }

    @Transactional
    public List<ConfigItemDto> update(Map<String, String> values, Long actorId) {
        if (values == null || values.isEmpty()) {
            return list();
        }
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (!DEFAULTS.containsKey(entry.getKey())) {
                throw new BizException(ErrorCode.SYS_004, "配置项不在白名单：" + entry.getKey());
            }
            validate(entry.getKey(), entry.getValue());
            SysConfig config = repository.findByConfigKey(entry.getKey()).orElseGet(() -> {
                SysConfig created = new SysConfig();
                created.setConfigKey(entry.getKey());
                return created;
            });
            config.setConfigValue(entry.getValue());
            config.setUpdatedBy(actorId);
            repository.save(config);
        }
        return list();
    }

    private void validate(String key, String value) {
        if (value == null) {
            throw new BizException(ErrorCode.SYS_005, "配置值不能为空");
        }
        if (key.contains("days") || key.contains("max") || key.contains("size")
                || key.contains("concurrency") || key.contains("fail") || key.contains("mins")
                || key.contains("bytes") || key.contains("sec")) {
            try {
                long parsed = Long.parseLong(value);
                if (parsed < 0) {
                    throw new NumberFormatException();
                }
            } catch (NumberFormatException e) {
                throw new BizException(ErrorCode.SYS_005, "配置值必须为非负整数：" + key);
            }
        }
    }
}