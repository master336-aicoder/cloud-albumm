package com.cloudalbum.geo.service;

import com.cloudalbum.common.task.TaskContext;
import com.cloudalbum.common.task.TaskHandler;
import com.cloudalbum.common.task.TaskType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/** 在线安装 PMTiles：流式下载 → 头校验 → SHA-256 校验 → 原子落盘。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MapPackTaskHandler implements TaskHandler {

    private final MapPackService mapPackService;

    @Override
    public TaskType type() {
        return TaskType.MAP_PACK_INSTALL;
    }

    @Override
    public void handle(TaskContext context) throws Exception {
        String name = String.valueOf(context.payload().get("name"));
        String url = String.valueOf(context.payload().get("url"));
        String expected = String.valueOf(context.payload().getOrDefault("sha256", ""));
        Path dir = mapPackService.dir();
        Path temp = dir.resolve(name + ".downloading");
        long done = 0;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(15))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(30))
                    .GET()
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                throw new IOException("下载失败：HTTP " + response.statusCode());
            }
            long total = response.headers().firstValueAsLong("content-length").orElse(-1);
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[1 << 16];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    if (context.isCancelled()) {
                        return;
                    }
                    out.write(buffer, 0, read);
                    done += read;
                    if (total > 0) {
                        context.progress((int) Math.min(100, done * 100 / total), done, total);
                    }
                }
            }
            if (Files.size(temp) < 128) {
                throw new IOException("文件过小，不是有效 PMTiles");
            }
            PMTilesReader.readHeader(temp);
            String actual = MapPackService.sha256(temp);
            if (!expected.isBlank() && !expected.equalsIgnoreCase(actual)) {
                throw new IOException("SHA-256 校验失败");
            }
            Path target = dir.resolve(name + ".pmtiles");
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            mapPackService.writeManifest(target, url, actual);
            context.progress(100, done, total > 0 ? total : done);
            context.log("map pack installed: " + name + " bytes=" + done + " sha256=" + actual);
        } finally {
            if (Files.exists(temp)) {
                Files.deleteIfExists(temp);
            }
        }
    }
}