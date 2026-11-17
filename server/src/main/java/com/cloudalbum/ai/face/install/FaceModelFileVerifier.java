package com.cloudalbum.ai.face.install;

import com.cloudalbum.common.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;

/** 唯一文件校验实现：安装前 SKIPPED、离线校验、安装后 VERIFY 共用同一口径。 */
@Component
@RequiredArgsConstructor
public class FaceModelFileVerifier {

    public enum VerdictResult {
        OK, NOT_INSTALLED, SIZE_INVALID, HTML_RESPONSE, CHECKSUM_MISMATCH
    }

    public record FileVerdict(boolean present, long bytes, VerdictResult result) {
    }

    private final AppProperties props;

    public FileVerdict verify(Path target, FaceModelSourceCatalog.Endpoint spec) {
        if (target == null || !Files.isRegularFile(target)) {
            return new FileVerdict(false, 0, VerdictResult.NOT_INSTALLED);
        }
        long bytes;
        try {
            bytes = Files.size(target);
        } catch (Exception e) {
            return new FileVerdict(false, 0, VerdictResult.NOT_INSTALLED);
        }
        long minBytes = Math.max(0, props.getAi().getFace().getInstall().getMinBytes());
        if (bytes <= minBytes) {
            return new FileVerdict(true, bytes, VerdictResult.SIZE_INVALID);
        }
        try {
            if (firstByte(target) == 0x3C) {
                return new FileVerdict(true, bytes, VerdictResult.HTML_RESPONSE);
            }
            if (spec != null && spec.sha256() != null && !spec.sha256().isBlank()
                    && !sha256(target).equalsIgnoreCase(spec.sha256())) {
                return new FileVerdict(true, bytes, VerdictResult.CHECKSUM_MISMATCH);
            }
        } catch (Exception e) {
            return new FileVerdict(true, bytes, VerdictResult.CHECKSUM_MISMATCH);
        }
        return new FileVerdict(true, bytes, VerdictResult.OK);
    }

    public static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static int firstByte(Path path) throws Exception {
        try (InputStream in = Files.newInputStream(path)) {
            return in.read();
        }
    }
}