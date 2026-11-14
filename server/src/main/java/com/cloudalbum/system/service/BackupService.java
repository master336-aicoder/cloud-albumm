package com.cloudalbum.system.service;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 元数据备份：manifest.json + db/snapshot.json；恢复前校验 schemaVersion 与 sha256。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BackupService {

    private static final List<String> TABLES = List.of(
            "app_user", "family_group", "membership", "storage_backend", "library", "library_backend",
            "asset", "asset_variant", "album", "album_asset", "tag", "asset_tag", "person", "person_asset",
            "user_asset_state", "share_link", "share_item", "upload_session", "acl_grant", "asset_path",
            "saved_search", "device_pairing", "client_device", "sys_config");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final AppProperties props;

    public Path exportBackup(Long taskId) throws Exception {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        Map<String, Object> counts = new LinkedHashMap<>();
        for (String table : TABLES) {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList("select * from " + table).stream()
                    .map(this::normalizeRow).toList();
            snapshot.put(table, rows);
            counts.put(table, rows.size());
        }
        byte[] snapshotBytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(snapshot);
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schemaVersion", schemaVersion());
        manifest.put("createdAt", Instant.now().toString());
        manifest.put("snapshotSha256", sha256(snapshotBytes));
        manifest.put("tables", counts);
        byte[] manifestBytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(manifest);

        Path dir = Path.of(props.getBackupDir()).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        Path zip = dir.resolve(fileName(taskId));
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry("manifest.json"));
            zos.write(manifestBytes);
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("db/snapshot.json"));
            zos.write(snapshotBytes);
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("config/instance.json"));
            zos.write(objectMapper.writeValueAsBytes(Map.of("name", props.getInstanceName())));
            zos.closeEntry();
        }
        return zip;
    }

    public Map<String, Object> restore(Path zipPath) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (InputStream in = Files.newInputStream(zipPath); ZipInputStream zis = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), zis.readAllBytes());
            }
        }
        byte[] manifestBytes = entries.get("manifest.json");
        byte[] snapshotBytes = entries.get("db/snapshot.json");
        if (manifestBytes == null || snapshotBytes == null) {
            throw new BizException(ErrorCode.SYS_007, "备份包缺少 manifest.json 或 db/snapshot.json");
        }
        Map<String, Object> manifest = objectMapper.readValue(manifestBytes, new TypeReference<>() {
        });
        String expectedVersion = schemaVersion();
        if (!expectedVersion.equals(String.valueOf(manifest.get("schemaVersion")))) {
            throw new BizException(ErrorCode.SYS_006, "备份包版本 " + manifest.get("schemaVersion")
                    + " 与当前 " + expectedVersion + " 不兼容");
        }
        if (!sha256(snapshotBytes).equals(String.valueOf(manifest.get("snapshotSha256")))) {
            throw new BizException(ErrorCode.SYS_007, "备份包校验失败");
        }
        Map<String, List<Map<String, Object>>> snapshot = objectMapper.readValue(snapshotBytes,
                new TypeReference<>() {
                });
        Map<String, Object> report = new LinkedHashMap<>();
        for (String table : TABLES.reversed()) {
            try {
                jdbcTemplate.update("delete from " + table);
            } catch (Exception e) {
                log.debug("skip delete {}: {}", table, e.getMessage());
            }
        }
        for (String table : TABLES) {
            List<Map<String, Object>> rows = snapshot.getOrDefault(table, List.of());
            List<String> columns = rows.isEmpty() ? List.of()
                    : new ArrayList<>(rows.get(0).keySet());
            int restored = 0;
            for (Map<String, Object> row : rows) {
                String placeholders = String.join(",", java.util.Collections.nCopies(columns.size(), "?"));
                String sql = "insert into " + table + " (" + String.join(",", columns) + ") values (" + placeholders + ")";
                try {
                    jdbcTemplate.update(sql, columns.stream().map(row::get).toArray());
                    restored++;
                } catch (Exception e) {
                    log.warn("restore row failed table={} reason={}", table, e.getMessage());
                }
            }
            report.put(table, restored);
        }
        report.put("schemaVersion", expectedVersion);
        return report;
    }

    public Path pathFor(Long taskId) {
        return Path.of(props.getBackupDir()).toAbsolutePath().normalize().resolve(fileName(taskId));
    }

    public String schemaVersion() {
        try {
            String version = jdbcTemplate.queryForObject(
                    "select version from flyway_schema_history order by installed_rank desc limit 1", String.class);
            return version == null ? "4" : version;
        } catch (Exception e) {
            return "4";
        }
    }

    public void validateUpload(Path path) {
        if (!Files.exists(path) || path.toFile().length() == 0) {
            throw new BizException(ErrorCode.SYS_007);
        }
    }

    private String fileName(Long taskId) {
        return "cloudalbum-backup-" + taskId + ".zip";
    }

    /** JDBC 时间/二进制值转为可跨库回放的 JSON 标量。 */
    private Map<String, Object> normalizeRow(Map<String, Object> row) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        row.forEach((key, value) -> normalized.put(key, normalizeValue(value)));
        return normalized;
    }

    private Object normalizeValue(Object value) {
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        if (value instanceof java.time.OffsetDateTime offset) {
            return offset.toInstant().toString();
        }
        if (value instanceof java.time.LocalDateTime local) {
            return local.toInstant(java.time.ZoneOffset.UTC).toString();
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate().toString();
        }
        if (value instanceof byte[] bytes) {
            return java.util.Base64.getEncoder().encodeToString(bytes);
        }
        return value;
    }

    private String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }
}