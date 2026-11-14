package com.cloudalbum.indexing.metadata;

import com.cloudalbum.common.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 媒体探测：扩展名白名单、MIME、图片尺寸、dHash 与 4x4 占位色。
 * 解码失败不阻断索引（exif/variant 降级）。
 */
@Component
@RequiredArgsConstructor
public class MediaInspector {

    private static final Map<String, String> MIME = Map.ofEntries(
            Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"),
            Map.entry("png", "image/png"), Map.entry("webp", "image/webp"),
            Map.entry("gif", "image/gif"), Map.entry("bmp", "image/bmp"),
            Map.entry("tif", "image/tiff"), Map.entry("tiff", "image/tiff"),
            Map.entry("heic", "image/heic"), Map.entry("heif", "image/heif"),
            Map.entry("avif", "image/avif"),
            Map.entry("mp4", "video/mp4"), Map.entry("m4v", "video/x-m4v"),
            Map.entry("mov", "video/quicktime"), Map.entry("avi", "video/x-msvideo"),
            Map.entry("mkv", "video/x-matroska"), Map.entry("webm", "video/webm"));

    private final AppProperties props;

    public Set<String> imageExtensions() {
        return new HashSet<>(normalize(props.getLibrary().getAllowedExtensions().get("image")));
    }

    public Set<String> videoExtensions() {
        return new HashSet<>(normalize(props.getLibrary().getAllowedExtensions().get("video")));
    }

    public boolean isAllowed(String fileName) {
        String ext = extension(fileName);
        return imageExtensions().contains(ext) || videoExtensions().contains(ext);
    }

    public boolean isVideo(String fileName) {
        return videoExtensions().contains(extension(fileName));
    }

    public String mime(String fileName) {
        return MIME.getOrDefault(extension(fileName), "application/octet-stream");
    }

    public ImageMeta inspect(InputStream inputStream) {
        try {
            BufferedImage image = ImageIO.read(inputStream);
            if (image == null) {
                return ImageMeta.unavailable();
            }
            int width = image.getWidth();
            int height = image.getHeight();
            long hash = dHash(image);
            String placeholder = placeholder(image);
            return new ImageMeta(width, height, hash, placeholder, true);
        } catch (IOException | RuntimeException e) {
            return ImageMeta.unavailable();
        }
    }

    public static long dHash(BufferedImage src) {
        BufferedImage gray = new BufferedImage(9, 8, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D graphics = gray.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(src, 0, 0, 9, 8, null);
        } finally {
            graphics.dispose();
        }
        long bits = 0L;
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int left = gray.getRaster().getSample(x, y, 0);
                int right = gray.getRaster().getSample(x + 1, y, 0);
                bits = (bits << 1) | (left > right ? 1 : 0);
            }
        }
        return bits;
    }

    public static int hamming(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    private String placeholder(BufferedImage src) {
        BufferedImage small = new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = small.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(src, 0, 0, 4, 4, null);
        } finally {
            graphics.dispose();
        }
        byte[] rgb = new byte[48];
        int index = 0;
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                int color = small.getRGB(x, y);
                rgb[index++] = (byte) ((color >> 16) & 0xFF);
                rgb[index++] = (byte) ((color >> 8) & 0xFF);
                rgb[index++] = (byte) (color & 0xFF);
            }
        }
        return Base64.getEncoder().encodeToString(rgb);
    }

    private String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private List<String> normalize(List<String> values) {
        return values == null ? List.of() : values.stream().map(v -> v.toLowerCase(Locale.ROOT)).toList();
    }

    public record ImageMeta(Integer width, Integer height, Long phash, String placeholder, boolean decoded) {

        public static ImageMeta unavailable() {
            return new ImageMeta(null, null, null, null, false);
        }
    }
}