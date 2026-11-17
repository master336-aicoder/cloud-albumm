package com.cloudalbum.ai.face.install;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.task.NonRetryableTaskException;
import com.cloudalbum.common.task.TaskContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** 受控下载：流式、可取消、总超时、拒绝 HTML/短文件；URL 只来自服务端来源配置。 */
@Component
@RequiredArgsConstructor
public class FaceModelDownloader {

    public record DownloadResult(long bytes, String sha256) {
    }

    private final AppProperties props;

    public DownloadResult downloadTo(FaceModelSourceCatalog.Endpoint endpoint, Path partFile, TaskContext ctx) {
        return downloadTo(endpoint, partFile, ctx, null);
    }

    public DownloadResult downloadTo(FaceModelSourceCatalog.Endpoint endpoint, Path partFile, TaskContext ctx,
                                     ProgressListener listener) {
        long started = System.currentTimeMillis();
        long totalTimeout = props.getAi().getFace().getInstall().getTotalTimeoutMs();
        long minBytes = props.getAi().getFace().getInstall().getMinBytes();
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofMillis(props.getAi().getFace().getInstall().getConnectTimeoutMs()))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint.url()))
                    .timeout(Duration.ofMillis(props.getAi().getFace().getInstall().getReadTimeoutMs()))
                    .GET()
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                throw new NonRetryableTaskException("HTTP_STATUS", "下载失败：HTTP " + response.statusCode());
            }
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            if (contentType.toLowerCase().contains("text/html")) {
                throw new NonRetryableTaskException("HTML_RESPONSE", "来源返回 HTML，已拒绝");
            }
            long total = response.headers().firstValueAsLong("Content-Length").orElse(-1);
            long done = 0;
            long lastReport = 0;
            Files.createDirectories(partFile.getParent());
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(partFile)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (ctx.isCancelled()) {
                        throw new NonRetryableTaskException("CANCELLED", "已取消");
                    }
                    if (System.currentTimeMillis() - started > totalTimeout) {
                        throw new NonRetryableTaskException("TIMEOUT", "下载超时");
                    }
                    out.write(buffer, 0, read);
                    done += read;
                    long now = System.currentTimeMillis();
                    if (now - lastReport >= 500) {
                        lastReport = now;
                        int percent = total > 0 ? (int) Math.min(70, 2 + done * 68 / total) : -1;
                        ctx.progress(percent, done, total);
                        if (listener != null) {
                            listener.onProgress(percent < 0 ? null : percent, done, total);
                        }
                    }
                }
            }
            if (done <= minBytes) {
                Files.deleteIfExists(partFile);
                throw new NonRetryableTaskException("SIZE_INVALID", "文件过小");
            }
            if (firstByte(partFile) == 0x3C) {
                Files.deleteIfExists(partFile);
                throw new NonRetryableTaskException("HTML_RESPONSE", "首字节为 HTML");
            }
            String hash = FaceModelFileVerifier.sha256(partFile);
            if (endpoint.sha256() != null && !endpoint.sha256().isBlank() && !hash.equalsIgnoreCase(endpoint.sha256())) {
                Files.deleteIfExists(partFile);
                throw new NonRetryableTaskException("CHECKSUM_MISMATCH", "文件校验失败");
            }
            return new DownloadResult(done, hash);
        } catch (NonRetryableTaskException e) {
            throw e;
        } catch (HttpTimeoutException e) {
            throw new NonRetryableTaskException("TIMEOUT", "下载超时", e);
        } catch (Exception e) {
            throw new NonRetryableTaskException("NETWORK", "下载失败", e);
        }
    }

    public DownloadResult extractMember(Path zipFile, String member, String memberSha256, Path partFile) {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (entry.getName().endsWith("/" + member) || entry.getName().equals(member)) {
                    try (OutputStream out = Files.newOutputStream(partFile)) {
                        in.transferTo(out);
                    }
                    String hash = FaceModelFileVerifier.sha256(partFile);
                    if (memberSha256 != null && !memberSha256.isBlank() && !hash.equalsIgnoreCase(memberSha256)) {
                        Files.deleteIfExists(partFile);
                        throw new NonRetryableTaskException("CHECKSUM_MISMATCH", "成员校验失败");
                    }
                    return new DownloadResult(Files.size(partFile), hash);
                }
            }
            throw new NonRetryableTaskException("MEMBER_MISSING", "压缩包缺少指定成员");
        } catch (NonRetryableTaskException e) {
            throw e;
        } catch (Exception e) {
            throw new NonRetryableTaskException("ARCHIVE_INVALID", "压缩包解析失败", e);
        }
    }

    private static int firstByte(Path path) throws Exception {
        try (InputStream in = Files.newInputStream(path)) {
            return in.read();
        }
    }

    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(Integer percent, long doneBytes, long totalBytes);
    }
}