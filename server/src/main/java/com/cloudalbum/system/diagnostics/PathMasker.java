package com.cloudalbum.system.diagnostics;

import com.cloudalbum.common.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.file.Path;

/** 统一脱敏实现：路径转别名，连接串/异常转分类。其他类不得自行拼接掩码。 */
@Component
@RequiredArgsConstructor
public class PathMasker {

    private final AppProperties props;

    public String dataRootAlias() {
        return "<数据根>";
    }

    public String maskPath(Path path) {
        if (path == null) {
            return "<未知>";
        }
        Path normalized = path.toAbsolutePath().normalize();
        Path root = dataRoot();
        if (normalized.startsWith(root)) {
            return "<数据根>/" + root.relativize(normalized).toString().replace('\\', '/');
        }
        String fileName = normalized.getFileName() == null ? "" : normalized.getFileName().toString();
        return "<数据根>/" + fileName;
    }

    public String maskText(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String lower = text.toLowerCase();
        if (lower.contains("timeout") || lower.contains("timed out") || lower.contains("超时")) {
            return "连接超时";
        }
        if (lower.contains("refused") || lower.contains("拒绝")) {
            return "连接被拒绝";
        }
        if (lower.contains("unknown host") || lower.contains("dns")) {
            return "主机解析失败";
        }
        if (lower.contains("auth") || lower.contains("401") || lower.contains("403") || lower.contains("denied")) {
            return "认证失败";
        }
        return "连接失败";
    }

    private Path dataRoot() {
        Path cache = Path.of(props.getCacheDir()).toAbsolutePath().normalize();
        return cache.getParent() == null ? cache : cache.getParent();
    }
}