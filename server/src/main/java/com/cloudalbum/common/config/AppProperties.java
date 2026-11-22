package com.cloudalbum.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 应用配置基线（application.yml 的 app.*）。
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String instanceName = "CloudAlbum";
    private String secretKey = "";
    private Jwt jwt = new Jwt();

    private String cacheDir = "./data/cache";
    private String uploadDir = "./data/uploads";
    private String backupDir = "./data/backup";

    private Ai ai = new Ai();
    private SystemProbe system = new SystemProbe();
    private Bootstrap bootstrap = new Bootstrap();
    private Task task = new Task();
    private Library library = new Library();
    private Thumb thumb = new Thumb();
    private Share share = new Share();
    private Security security = new Security();
    private Transcode transcode = new Transcode();
    private Zip zip = new Zip();
    private Demo demo = new Demo();
    private Backup backup = new Backup();
    private Desktop desktop = new Desktop();

    @Data
    public static class Desktop {
        /** 单机模式（Tauri sidecar）：仅绑定回环地址时生效 */
        private boolean enabled = false;
    }

    @Data
    public static class Ai {
        private Face face = new Face();
    }

    @Data
    public static class Face {
        private String modelDir = "./data/models/face";
        private boolean enabled = true;
        private Install install = new Install();
        private Reload reload = new Reload();
    }

    @Data
    public static class Install {
        private boolean enabled = true;
        private int connectTimeoutMs = 15_000;
        private int readTimeoutMs = 1_800_000;
        private int totalTimeoutMs = 600_000;
        private int maxConcurrent = 1;
        private long minBytes = 1_024;
        private boolean allowHttpLoopback = false;
        private Map<String, Source> sources = new LinkedHashMap<>();
    }

    @Data
    public static class Source {
        private Endpoint detect = new Endpoint();
        private Endpoint embed = new Endpoint();
    }

    @Data
    public static class Endpoint {
        private String url = "";
        private String sha256 = "";
        private String member = "";
        private String memberSha256 = "";
        private long expectedBytes = 0;
    }

    @Data
    public static class Reload {
        private long timeoutMs = 30_000;
    }

    @Data
    public static class SystemProbe {
        private String glyphDir = "";
        private String pmtilesCli = "data/pmtiles-bin/pmtiles.exe";
        private String pmtilesWebPkg = "web/node_modules/pmtiles/package.json";
        private long probeTimeoutMs = 500;
    }

    @Data
    public static class Bootstrap {
        private Library library = new Library();

        @Data
        public static class Library {
            private boolean enabled = true;
            private String path = "";
            private String name = "本地下载图库";
            private String albumName = "默认相册";
            private boolean readOnly = true;
            private boolean includeSubdir = true;
            private int scanBelowAssetCount = 1;
            private List<String> forbiddenRoots = List.of("web");
            private String ownerUsername = "";
            private boolean failFast = false;
        }
    }

    @Data
    public static class Jwt {
        private String issuer = "cloudalbum";
        private Duration accessTtl = Duration.ofMinutes(15);
        private Duration refreshTtl = Duration.ofDays(7);
        private Duration shareSessionTtl = Duration.ofMinutes(30);
    }

    @Data
    public static class Task {
        private int workers = 4;
        private int thumbnailWorkers = 2;
        private int queueCapacity = 100_000;
        private int batchSize = 200;
        private long flushIntervalMs = 2_000;
        private int maxAttempts = 3;
    }

    @Data
    public static class Library {
        private long maxAssets = 50_000;
        private Map<String, List<String>> allowedExtensions = Map.of(
                "image", List.of("jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff", "heic", "heif", "avif"),
                "video", List.of("mp4", "mov", "m4v", "avi", "mkv", "webm"));
        private long maxFileBytes = 20L * 1024 * 1024 * 1024;
    }

    @Data
    public static class Thumb {
        private Map<String, Integer> sizes = Map.of("s", 320, "m", 800, "l", 1600);
        private Map<String, Integer> quality = Map.of("s", 78, "m", 82, "l", 85);
        private int gcRetainDays = 30;
    }

    @Data
    public static class Share {
        private int defaultTtlDays = 7;
        private int maxTtlDays = 365;
        private int maxItems = 500;
    }

    @Data
    public static class Security {
        private int loginMaxFail = 5;
        private int lockMinutes = 15;
        private Csrf csrf = new Csrf();
        private Argon2 argon2 = new Argon2();
        private RateLimit rateLimit = new RateLimit();
        private List<String> corsAllowedOrigins = List.of("http://localhost:5173");
    }

    @Data
    public static class Csrf {
        private boolean enabled = false;
        private String cookie = "ca_csrf";
    }

    @Data
    public static class Argon2 {
        private int memoryKb = 65_536;
        private int iterations = 3;
        private int parallelism = 4;
    }

    @Data
    public static class RateLimit {
        private int loginPerMinute = 5;
        private int shareUnlockPerMinute = 5;
        private int uploadPerMinute = 60;
        private int globalPerMinute = 600;
    }

    @Data
    public static class Transcode {
        private boolean enabled = true;
        private String ffmpeg = "ffmpeg";
        private int concurrency = 1;
    }

    @Data
    public static class Zip {
        private long maxBytes = 4L * 1024 * 1024 * 1024;
        private int maxItems = 2_000;
    }

    @Data
    public static class Demo {
        private boolean seed = true;
        private int seedCount = 24;
    }

    @Data
    public static class Backup {
        private boolean includeThumbs = false;
    }
}