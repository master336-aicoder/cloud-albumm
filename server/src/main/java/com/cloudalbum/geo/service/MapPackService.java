package com.cloudalbum.geo.service;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.common.task.TaskType;
import com.cloudalbum.geo.api.GeoDtos;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** PMTiles 瓦片包管理：在线安装（任务下载）、离线上传、列表与删除。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MapPackService {

    private static final Pattern NAME = Pattern.compile("[a-zA-Z0-9_-]{1,64}");

    private final ObjectProvider<TaskSubmitter> taskSubmitterProvider;

    @Value("${app.map.pack-dir:./data/maps}")
    private String packDir;

    public Path dir() {
        Path dir = Path.of(packDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (Exception ignored) {
            // 目录创建失败在 list/install 时体现
        }
        return dir;
    }

    /** 包文件路径（包名白名单校验，防止路径穿越）。 */
    public Path path(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            return dir().resolve("__invalid__.pmtiles");
        }
        return dir().resolve(name + ".pmtiles");
    }

    public List<GeoDtos.MapPack> list() {
        Path dir = dir();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (var stream = Files.list(dir)) {
            List<GeoDtos.MapPack> packs = new ArrayList<>();
            for (Path path : stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".pmtiles")).toList()) {
                packs.add(describe(path));
            }
            return packs;
        } catch (Exception e) {
            log.warn("map.packs scan failed dir={}", dir, e);
            return List.of();
        }
    }

    /** 只读包头事实：不计算哈希、不调用 dir()（避免重建目录）。 */
    public List<PackFacts> scanHeaderFacts() {
        Path scanDir = Path.of(packDir).toAbsolutePath().normalize();
        if (!Files.isDirectory(scanDir)) {
            return List.of();
        }
        try (var stream = Files.list(scanDir)) {
            return stream
                    .filter(path -> path.getFileName().toString().toLowerCase().endsWith(".pmtiles"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .limit(16)
                    .map(this::headerFacts)
                    .toList();
        } catch (Exception e) {
            log.warn("map.packs header scan failed", e);
            return List.of();
        }
    }

    private PackFacts headerFacts(Path path) {
        String fileName = path.getFileName().toString();
        String name = fileName.substring(0, fileName.length() - ".pmtiles".length());
        long size = 0;
        try {
            size = Files.size(path);
        } catch (Exception ignored) {
            // size 保持 0
        }
        try {
            PMTilesReader.Header header = PMTilesReader.readHeader(path);
            return new PackFacts(name, size, true, header.minZoom(), header.maxZoom());
        } catch (Exception e) {
            return new PackFacts(name, size, false, -1, -1);
        }
    }

    public record PackFacts(String name, long sizeBytes, boolean parsable, int minZoom, int maxZoom) {
    }

    public GeoDtos.MapPack describe(Path path) {
        String fileName = path.getFileName().toString();
        String name = fileName.substring(0, fileName.length() - ".pmtiles".length());
        long size = 0;
        try {
            size = Files.size(path);
        } catch (Exception ignored) {
            // size 保持 0
        }
        String sha256 = null;
        int minZoom = 0;
        int maxZoom = 0;
        int tileType = 1;
        double[] bbox = new double[]{-180, -90, 180, 90};
        boolean installed = true;
        try {
            PMTilesReader.Header header = PMTilesReader.readHeader(path);
            minZoom = header.minZoom();
            maxZoom = header.maxZoom();
            tileType = header.tileType();
            bbox = new double[]{header.minLon(), header.minLat(), header.maxLon(), header.maxLat()};
            sha256 = sha256(path);
        } catch (Exception e) {
            installed = false;
        }
        return new GeoDtos.MapPack(name, "1.0", installed, "© OpenStreetMap contributors",
                path.toString(), size, minZoom, maxZoom, bbox, sha256, tileType);
    }

    public GeoDtos.TaskResponse installOnline(String name, String url, String sha256, Long actorId) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new BizException(ErrorCode.COM_002, "瓦片包名称仅允许字母、数字、-、_");
        }
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            throw new BizException(ErrorCode.COM_002, "下载地址需为 http(s)");
        }
        Map<String, Object> payload = Map.of("name", name, "url", url, "sha256", sha256 == null ? "" : sha256);
        TaskSubmitter.TaskRef ref = taskSubmitterProvider.getObject().submit(TaskSpec.of(
                TaskType.MAP_PACK_INSTALL, null, null, payload, "map-pack:" + name, actorId));
        return new GeoDtos.TaskResponse(ref.taskId(), ref.status());
    }

    public GeoDtos.MapPack installUpload(String name, MultipartFile file) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new BizException(ErrorCode.COM_002, "瓦片包名称仅允许字母、数字、-、_");
        }
        if (file == null || file.isEmpty()) {
            throw new BizException(ErrorCode.COM_002, "请选择 .pmtiles 文件");
        }
        Path dir = dir();
        Path target = dir.resolve(name + ".pmtiles");
        Path temp = dir.resolve(name + ".uploading");
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(temp) < 128) {
                throw new BizException(ErrorCode.COM_002, "文件过小，不是有效 PMTiles");
            }
            PMTilesReader.readHeader(temp);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return describe(target);
        } catch (BizException e) {
            deleteQuietly(temp);
            throw e;
        } catch (Exception e) {
            deleteQuietly(temp);
            throw new BizException(ErrorCode.COM_002, "PMTiles 解析失败：" + e.getMessage());
        }
    }

    public void delete(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new BizException(ErrorCode.COM_002, "非法瓦片包名称");
        }
        Path dir = dir();
        deleteQuietly(dir.resolve(name + ".pmtiles"));
        deleteQuietly(dir.resolve(name + ".manifest.json"));
    }

    public PMTilesReader.Tile tile(String pack, int z, int x, int y) {
        if (pack == null || !NAME.matcher(pack).matches()) {
            return null;
        }
        Path path = dir().resolve(pack + ".pmtiles");
        if (!Files.isReadable(path)) {
            return null;
        }
        try {
            return PMTilesReader.readTile(path, z, x, y);
        } catch (Exception e) {
            log.debug("tile read failed pack={} z={} x={} y={} reason={}", pack, z, x, y, e.getMessage());
            return null;
        }
    }

    public void writeManifest(Path packPath, String sourceUrl, String sha256) {
        try {
            String json = String.format(
                    "{\"name\":\"%s\",\"source\":\"%s\",\"sha256\":\"%s\",\"installedAt\":\"%s\"}",
                    packPath.getFileName().toString().replace(".pmtiles", ""), sourceUrl == null ? "" : sourceUrl,
                    sha256 == null ? "" : sha256, Instant.now());
            Files.writeString(dir().resolve(packPath.getFileName().toString().replace(".pmtiles", ".manifest.json")), json);
        } catch (Exception e) {
            log.warn("write map pack manifest failed: {}", e.getMessage());
        }
    }

    public static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[1 << 16];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (Exception ignored) {
            // ignore
        }
    }
}