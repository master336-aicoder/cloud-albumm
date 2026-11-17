package com.cloudalbum.system.diagnostics;

import com.cloudalbum.ai.face.FaceDtos;
import com.cloudalbum.ai.face.FaceEngineStatus;
import com.cloudalbum.ai.face.FaceModelDiagnosticsService;
import com.cloudalbum.ai.face.ModelRegistry;
import com.cloudalbum.ai.face.install.FaceModelInstallRegistry;
import com.cloudalbum.ai.face.install.FaceModelSourceCatalog;
import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.geo.service.MapPackService;
import com.cloudalbum.storage.repository.StorageBackendRepository;
import com.cloudalbum.system.api.AppVersion;
import com.cloudalbum.system.diagnostics.SystemComponentsDtos.ComponentItem;
import com.cloudalbum.system.diagnostics.SystemComponentsDtos.ComponentStatus;
import com.cloudalbum.system.diagnostics.SystemComponentsDtos.SystemComponents;
import com.cloudalbum.system.task.InMemoryTaskEngine;
import com.cloudalbum.system.task.TaskEngineStats;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 组件与工具包状态：并行只读探测，单项隔离与硬超时；不建连、不读整包、不重建 ONNX 会话。 */
@Service
@RequiredArgsConstructor
public class SystemComponentsService {

    private static final Pattern GLYPH_NAME = Pattern.compile("^(\\d+)-(\\d+)\\.pbf$");
    private static final Pattern VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");
    private static final long OVERALL_TIMEOUT_MS = 1800;
    private static final int MAX_GLYPHS = 256;

    private final FaceModelDiagnosticsService faceDiagnostics;
    private final ModelRegistry modelRegistry;
    private final FaceModelSourceCatalog faceSourceCatalog;
    private final FaceModelInstallRegistry faceInstallRegistry;
    private final MapPackService mapPackService;
    private final StorageBackendRepository storageBackendRepository;
    private final InMemoryTaskEngine taskEngine;
    private final AppProperties props;
    private final PathMasker masker;
    private final JdbcTemplate jdbcTemplate;

    private final ExecutorService probeExecutor = Executors.newFixedThreadPool(8, runnable -> {
        Thread thread = new Thread(runnable, "system-probe");
        thread.setDaemon(true);
        return thread;
    });

    private record ProbeTask(String id, String group, String groupLabel, String name, Supplier<ComponentItem> supplier) {
    }

    public SystemComponents probe() {
        String checkedAt = Instant.now().toString();
        GlyphStats glyphs = safeGlyphScan();

        List<ProbeTask> componentTasks = List.of(
                new ProbeTask("backend", "component", "基础组件", "后端服务", this::backend),
                new ProbeTask("database", "component", "基础组件", "数据库", this::database),
                new ProbeTask("face.model", "component", "AI 组件", "人脸模型", this::faceModel),
                new ProbeTask("map.pack", "component", "地图组件", "离线瓦片包", this::mapPack),
                new ProbeTask("font.glyph", "component", "地图组件", "字形分片", () -> fontGlyph(glyphs)),
                new ProbeTask("task.engine", "component", "基础组件", "任务引擎", this::taskEngineProbe),
                new ProbeTask("storage.backend", "component", "存储组件", "存储连接", this::storageBackend)
        );
        List<ProbeTask> toolTasks = List.of(
                new ProbeTask("toolchain.face.yunet", "toolchain", "人脸模型文件", "YuNet 检测模型",
                        () -> faceTool(ModelRegistry.ModelKind.FACE_DETECT, "toolchain.face.yunet", "YuNet 检测模型")),
                new ProbeTask("toolchain.face.embed", "toolchain", "人脸模型文件", "MobileFaceNet 特征模型",
                        () -> faceTool(ModelRegistry.ModelKind.FACE_EMBED, "toolchain.face.embed", "MobileFaceNet 特征模型")),
                new ProbeTask("toolchain.pmtiles.cli", "toolchain", "PMTiles CLI", "PMTiles CLI", this::pmtilesCli),
                new ProbeTask("toolchain.font.glyph", "toolchain", "字形分片", "地图字形分片", () -> glyphTool(glyphs)),
                new ProbeTask("toolchain.pmtiles.web", "toolchain", "pmtiles 前端包", "pmtiles 前端包", this::pmtilesWeb)
        );

        return new SystemComponents(runAll(componentTasks), runAll(toolTasks), checkedAt,
                "快照：反映本次检测时刻状态；不主动连接外部存储，存储状态为上次检测结果。");
    }

    private List<ComponentItem> runAll(List<ProbeTask> tasks) {
        long timeoutMs = Math.max(50, props.getSystem().getProbeTimeoutMs());
        List<CompletableFuture<ComponentItem>> futures = new ArrayList<>();
        for (ProbeTask task : tasks) {
            futures.add(CompletableFuture.supplyAsync(() -> {
                try {
                    return task.supplier().get();
                } catch (Exception e) {
                    return unknown(task);
                }
            }, probeExecutor)
                    .orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    .exceptionally(error -> unknown(task)));
        }
        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                    .orTimeout(OVERALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    .join();
        } catch (Exception ignored) {
            // 超时项由 getNow 兜底
        }
        List<ComponentItem> items = new ArrayList<>();
        for (int i = 0; i < tasks.size(); i++) {
            ComponentItem item = futures.get(i).getNow(null);
            items.add(item != null ? item : unknown(tasks.get(i)));
        }
        return items;
    }

    private ComponentItem unknown(ProbeTask task) {
        return new ComponentItem(task.id(), task.group(), task.groupLabel(), task.name(),
                ComponentStatus.UNKNOWN.name(), "检测失败", Map.of(), "查看后端日志后重试", 0);
    }

    private ComponentItem backend() {
        long start = System.nanoTime();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("version", AppVersion.CURRENT);
        detail.put("runtime", "Spring Boot");
        return item("backend", "component", "基础组件", "后端服务", ComponentStatus.NORMAL,
                "服务运行中", detail, "", start);
    }

    private ComponentItem database() {
        long start = System.nanoTime();
        try {
            jdbcTemplate.queryForObject("select 1", Integer.class);
            long queryMs = elapsed(start);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("queryMs", queryMs);
            ComponentStatus status = queryMs >= 1000 ? ComponentStatus.DEGRADED : ComponentStatus.NORMAL;
            return item("database", "component", "基础组件", "数据库", status,
                    status == ComponentStatus.NORMAL
                            ? "数据库可用（H2 内存库；重启后需重扫索引）"
                            : "数据库响应较慢（H2 内存库；重启后需重扫索引）",
                    detail, status == ComponentStatus.NORMAL ? "" : "检查数据库连接与负载", start);
        } catch (Exception e) {
            return item("database", "component", "基础组件", "数据库", ComponentStatus.MISSING,
                    "数据库不可用（H2 内存库；重启后需重扫索引）", Map.of(), "检查数据库连接", start);
        }
    }

    private ComponentItem faceModel() {
        long start = System.nanoTime();
        FaceDtos.ModelReason reason = faceDiagnostics.reason();
        ComponentStatus status;
        switch (reason) {
            case OK -> status = ComponentStatus.NORMAL;
            case ENGINE_FAILED, DISABLED -> status = ComponentStatus.DEGRADED;
            default -> status = ComponentStatus.MISSING;
        }
        ModelRegistry.ModelFileFacts detect = modelRegistry.fileFacts(ModelRegistry.ModelKind.FACE_DETECT);
        ModelRegistry.ModelFileFacts embed = modelRegistry.fileFacts(ModelRegistry.ModelKind.FACE_EMBED);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reason", reason.name());
        detail.put("dirAlias", faceDiagnostics.dirAlias());
        detail.put("yunetOk", detect.ok());
        detail.put("embedOk", embed.ok());
        detail.put("engine", faceDiagnostics.engineState().name());
        FaceEngineStatus.Snapshot snapshot = faceDiagnostics.engineSnapshot();
        detail.put("installEnabled", faceSourceCatalog.enabled());
        detail.put("installActiveTaskId", faceInstallRegistry.activeTaskId());
        detail.put("reloadState", "RELOADING".equals(snapshot.state().name()) ? "RELOADING" : "IDLE");
        detail.put("lastReloadResult", snapshot.lastReloadResult());
        detail.put("lastReloadElapsedMs", snapshot.lastReloadElapsedMs());
        detail.put("lastAttemptAt", snapshot.lastAttemptAt() == null ? null : snapshot.lastAttemptAt().toString());
        detail.put("lastSucceededAt", snapshot.lastSucceededAt() == null ? null : snapshot.lastSucceededAt().toString());
        String summary;
        if (status == ComponentStatus.NORMAL) {
            summary = "人脸模型可用";
        } else if (status == ComponentStatus.DEGRADED) {
            summary = "人脸模型降级（原因：" + reason + "）；人物识别不可用，聚类仍可用";
        } else {
            summary = "人脸模型不可用（原因：" + reason + "）；人物识别不可用，聚类仍可用";
        }
        String hint = status == ComponentStatus.NORMAL ? ""
                : "执行 pwsh scripts/fetch-face-models.ps1，目标 " + faceDiagnostics.dirAlias()
                        + "；或在本面板安装/修复（OWNER/ADMIN）；安装后需重启后端";
        return item("face.model", "component", "AI 组件", "人脸模型", status, summary, detail, hint, start);
    }

    private ComponentItem mapPack() {
        long start = System.nanoTime();
        List<MapPackService.PackFacts> packs = mapPackService.scanHeaderFacts();
        long parsable = packs.stream().filter(MapPackService.PackFacts::parsable).count();
        long invalid = packs.size() - parsable;
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("total", packs.size());
        detail.put("bytes", packs.stream().mapToLong(MapPackService.PackFacts::sizeBytes).sum());
        detail.put("parsable", parsable);
        detail.put("invalid", invalid);
        if (packs.isEmpty()) {
            return item("map.pack", "component", "地图组件", "离线瓦片包", ComponentStatus.MISSING,
                    "未检测到瓦片包（地名不可用，降级为内置中国国界）", detail,
                    "执行 pwsh scripts/fetch-china-pmtiles.ps1 获取瓦片包", start);
        }
        if (invalid > 0) {
            return item("map.pack", "component", "地图组件", "离线瓦片包", ComponentStatus.DEGRADED,
                    invalid + " 个瓦片包无法解析", detail, "重新下载或校验瓦片包文件", start);
        }
        return item("map.pack", "component", "地图组件", "离线瓦片包", ComponentStatus.NORMAL,
                "瓦片包可用：" + packs.size() + " 个", detail, "", start);
    }

    private ComponentItem fontGlyph(GlyphStats glyphs) {
        long start = System.nanoTime();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("total", glyphs.total());
        detail.put("valid", glyphs.valid());
        detail.put("invalid", glyphs.invalid());
        detail.put("source", glyphs.source());
        ComponentStatus status;
        String summary;
        if (glyphs.total() == 0) {
            status = ComponentStatus.MISSING;
            summary = "未检测到字形分片（地图地名不可用）";
        } else if (glyphs.invalid() > 0) {
            status = ComponentStatus.DEGRADED;
            summary = "字形分片部分不合法（合法 " + glyphs.valid() + " / 共 " + glyphs.total() + "）";
        } else {
            status = ComponentStatus.NORMAL;
            summary = "字形分片可用：" + glyphs.valid() + " 个";
        }
        return item("font.glyph", "component", "地图组件", "字形分片", status, summary, detail,
                status == ComponentStatus.NORMAL ? "" : "执行 pwsh scripts/fetch-map-glyphs.ps1", start);
    }

    private ComponentItem taskEngineProbe() {
        long start = System.nanoTime();
        TaskEngineStats stats = taskEngine.stats();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("workers", stats.workers());
        detail.put("queued", stats.queued());
        detail.put("running", stats.running());
        detail.put("failed", stats.failed());
        detail.put("maxAttempts", stats.maxAttempts());
        ComponentStatus status;
        String summary;
        if (!stats.runningFlag() || stats.workers() <= 0) {
            status = ComponentStatus.MISSING;
            summary = "任务引擎未启动（workers=" + stats.workers() + "）";
        } else if (stats.failed() >= 10 || stats.queued() >= Math.max(1, stats.workers()) * 10) {
            status = ComponentStatus.DEGRADED;
            summary = "任务引擎繁忙（排队 " + stats.queued() + "，失败 " + stats.failed() + "）";
        } else {
            status = ComponentStatus.NORMAL;
            summary = "任务引擎运行中（workers=" + stats.workers() + "）";
        }
        return item("task.engine", "component", "基础组件", "任务引擎", status, summary, detail,
                status == ComponentStatus.NORMAL ? "" : "在任务中心查看并重试失败任务", start);
    }

    private ComponentItem storageBackend() {
        long start = System.nanoTime();
        List<Object[]> rows;
        try {
            rows = storageBackendRepository.countGroupByStatus();
        } catch (Exception e) {
            return item("storage.backend", "component", "存储组件", "存储连接", ComponentStatus.UNKNOWN,
                    "存储状态读取失败（仅反映上次检测结果）", Map.of(), "打开存储设置重新检测", start);
        }
        long online = 0;
        long offline = 0;
        long unknown = 0;
        for (Object[] row : rows) {
            String state = row[0] == null ? "UNKNOWN" : String.valueOf(row[0]);
            long count = row[1] instanceof Number number ? number.longValue() : 0;
            if ("ONLINE".equalsIgnoreCase(state)) {
                online += count;
            } else if ("OFFLINE".equalsIgnoreCase(state)) {
                offline += count;
            } else {
                unknown += count;
            }
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("online", online);
        detail.put("offline", offline);
        detail.put("unknown", unknown);
        if (rows.isEmpty()) {
            return item("storage.backend", "component", "存储组件", "存储连接", ComponentStatus.MISSING,
                    "未配置存储后端（仅反映上次检测结果）", detail, "在存储设置中添加存储后端", start);
        }
        ComponentStatus status = offline > 0 || unknown > 0 ? ComponentStatus.DEGRADED : ComponentStatus.NORMAL;
        return item("storage.backend", "component", "存储组件", "存储连接", status,
                "存储后端：" + online + " 在线 / " + offline + " 离线 / " + unknown + " 未知（仅反映上次检测结果）",
                detail, status == ComponentStatus.NORMAL ? "" : "在组件面板点击“立即测试”更新状态", start);
    }

    private ComponentItem faceTool(ModelRegistry.ModelKind kind, String id, String name) {
        long start = System.nanoTime();
        ModelRegistry.ModelFileFacts facts = modelRegistry.fileFacts(kind);
        ComponentStatus status;
        if (facts.reason() == FaceDtos.ModelReason.OK) {
            status = ComponentStatus.NORMAL;
        } else if (facts.exists()) {
            status = ComponentStatus.DEGRADED;
        } else {
            status = ComponentStatus.MISSING;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("fileName", facts.fileName());
        detail.put("bytes", facts.sizeBytes());
        return item(id, "toolchain", "人脸模型文件", name, status,
                status == ComponentStatus.NORMAL ? facts.fileName() + " 已安装" : facts.fileName() + " 缺失或不完整",
                detail, status == ComponentStatus.NORMAL ? "" : "执行 pwsh scripts/fetch-face-models.ps1", start);
    }

    private ComponentItem pmtilesCli() {
        long start = System.nanoTime();
        Path cli = Path.of(props.getSystem().getPmtilesCli()).toAbsolutePath().normalize();
        boolean exists = Files.isRegularFile(cli);
        boolean executable = exists && Files.isExecutable(cli);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("exists", exists);
        detail.put("executable", executable);
        ComponentStatus status = !exists ? ComponentStatus.MISSING
                : executable ? ComponentStatus.NORMAL : ComponentStatus.DEGRADED;
        return item("toolchain.pmtiles.cli", "toolchain", "PMTiles CLI", "PMTiles CLI", status,
                status == ComponentStatus.NORMAL ? "pmtiles 可执行" : "pmtiles CLI 缺失或不可执行",
                detail, status == ComponentStatus.NORMAL ? "" : "执行 scripts/fetch-china-pmtiles.ps1 自动下载", start);
    }

    private ComponentItem glyphTool(GlyphStats glyphs) {
        long start = System.nanoTime();
        ComponentStatus status;
        if (glyphs.total() == 0) {
            status = ComponentStatus.MISSING;
        } else if (glyphs.invalid() > 0 || glyphs.truncated()) {
            status = ComponentStatus.DEGRADED;
        } else {
            status = ComponentStatus.NORMAL;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("total", glyphs.total());
        detail.put("valid", glyphs.valid());
        detail.put("source", glyphs.source());
        return item("toolchain.font.glyph", "toolchain", "字形分片", "地图字形分片", status,
                status == ComponentStatus.NORMAL ? "字形分片完整（" + glyphs.valid() + " 个）" : "字形分片缺失或不合法",
                detail, status == ComponentStatus.NORMAL ? "" : "执行 pwsh scripts/fetch-map-glyphs.ps1", start);
    }

    private ComponentItem pmtilesWeb() {
        long start = System.nanoTime();
        Path pkg = Path.of(props.getSystem().getPmtilesWebPkg()).toAbsolutePath().normalize();
        String version = null;
        if (Files.isRegularFile(pkg)) {
            try {
                Matcher matcher = VERSION.matcher(Files.readString(pkg));
                if (matcher.find()) {
                    version = matcher.group(1);
                }
            } catch (Exception ignored) {
                version = null;
            }
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        if (version != null) {
            detail.put("version", version);
            return item("toolchain.pmtiles.web", "toolchain", "pmtiles 前端包", "pmtiles 前端包", ComponentStatus.NORMAL,
                    "pmtiles 前端包 v" + version, detail, "", start);
        }
        boolean bundled = getClass().getResource("/static/index.html") != null;
        if (bundled) {
            return item("toolchain.pmtiles.web", "toolchain", "pmtiles 前端包", "pmtiles 前端包", ComponentStatus.DEGRADED,
                    "随构建产物打包，版本不可见", detail, "在源码环境核对 web/package.json", start);
        }
        return item("toolchain.pmtiles.web", "toolchain", "pmtiles 前端包", "pmtiles 前端包", ComponentStatus.MISSING,
                "未检测到 pmtiles 前端包", detail, "执行 npm --prefix web install", start);
    }

    private GlyphStats safeGlyphScan() {
        try {
            return scanGlyphs();
        } catch (Exception e) {
            return new GlyphStats(0, 0, 0, "none", false);
        }
    }

    /** 显式 glyph-dir 不回落；否则 public 优先；最后 classpath 兜底。 */
    private GlyphStats scanGlyphs() {
        String configured = props.getSystem().getGlyphDir();
        if (configured != null && !configured.isBlank()) {
            return scanGlyphDir(Path.of(configured).toAbsolutePath().normalize(), "config");
        }
        Path publicDir = Path.of("web", "public", "fonts", "Noto Sans Regular").toAbsolutePath().normalize();
        if (Files.isDirectory(publicDir)) {
            GlyphStats publicStats = scanGlyphDir(publicDir, "public");
            if (publicStats.total() > 0) {
                return publicStats;
            }
        }
        return scanGlyphsFromClasspath();
    }

    private GlyphStats scanGlyphDir(Path dir, String source) {
        if (!Files.isDirectory(dir)) {
            return new GlyphStats(0, 0, 0, source, false);
        }
        List<Path> files;
        try (Stream<Path> stream = Files.list(dir)) {
            files = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".pbf"))
                    .sorted()
                    .limit(MAX_GLYPHS)
                    .toList();
        } catch (Exception e) {
            return new GlyphStats(0, 0, 0, source, false);
        }
        int valid = 0;
        int invalid = 0;
        for (Path file : files) {
            if (isValidGlyph(file)) {
                valid++;
            } else {
                invalid++;
            }
        }
        return new GlyphStats(files.size(), valid, invalid, source, files.size() >= MAX_GLYPHS);
    }

    private GlyphStats scanGlyphsFromClasspath() {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources("classpath*:static/fonts/*/*.pbf");
            int total = 0;
            int valid = 0;
            int invalid = 0;
            for (Resource resource : resources) {
                if (total >= MAX_GLYPHS) {
                    break;
                }
                total++;
                try (InputStream in = resource.getInputStream()) {
                    if (isValidGlyphBytes(resource.getFilename(), in.readAllBytes())) {
                        valid++;
                    } else {
                        invalid++;
                    }
                } catch (Exception e) {
                    invalid++;
                }
            }
            return new GlyphStats(total, valid, invalid, total == 0 ? "none" : "classpath", total >= MAX_GLYPHS);
        } catch (Exception e) {
            return new GlyphStats(0, 0, 0, "none", false);
        }
    }

    private static boolean isValidGlyph(Path file) {
        try {
            if (Files.size(file) < 1024) {
                return false;
            }
            try (InputStream in = Files.newInputStream(file)) {
                return isValidGlyphBytes(file.getFileName().toString(), in.readAllBytes());
            }
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isValidGlyphBytes(String fileName, byte[] bytes) {
        if (fileName == null || bytes == null || bytes.length < 1024) {
            return false;
        }
        Matcher matcher = GLYPH_NAME.matcher(fileName);
        if (!matcher.matches()) {
            return false;
        }
        long start;
        long end;
        try {
            start = Long.parseLong(matcher.group(1));
            end = Long.parseLong(matcher.group(2));
        } catch (NumberFormatException e) {
            return false;
        }
        if (start % 256 != 0 || end != Math.min(start + 255, 65535)) {
            return false;
        }
        return (bytes[0] & 0xFF) != 0x3C;
    }

    private ComponentItem item(String id, String group, String groupLabel, String name, ComponentStatus status,
                               String summary, Map<String, Object> detail, String hint, long startNanos) {
        String safeSummary = summary == null ? "" : summary.length() > 120 ? summary.substring(0, 120) : summary;
        String safeHint = status == ComponentStatus.NORMAL ? "" : (hint == null || hint.isBlank() ? "查看部署手册" : hint);
        Map<String, Object> safeDetail = detail == null ? Map.of() : new LinkedHashMap<>(detail);
        return new ComponentItem(id, group, groupLabel, name, status.name(), safeSummary, safeDetail, safeHint,
                elapsed(startNanos));
    }

    private static long elapsed(long startNanos) {
        return Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
    }

    private record GlyphStats(int total, int valid, int invalid, String source, boolean truncated) {
    }
}