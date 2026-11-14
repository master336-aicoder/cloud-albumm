package com.cloudalbum.indexing.thumbnail;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.AssetVariant;
import com.cloudalbum.library.domain.SizeCode;
import com.cloudalbum.library.domain.VariantStatus;
import com.cloudalbum.library.repository.AssetRepository;
import com.cloudalbum.library.repository.AssetVariantRepository;
import com.cloudalbum.storage.service.AdapterFactory;
import com.cloudalbum.storage.service.BackendService;
import com.cloudalbum.storage.spi.StorageAdapter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 派生件生成：内容寻址缓存，S/M/L 三档；解码失败返回降级占位图。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ThumbnailService {

    private final AppProperties props;
    private final AdapterFactory adapterFactory;
    private final BackendService backendService;
    private final AssetRepository assetRepository;
    private final AssetVariantRepository variantRepository;

    public AssetVariant ensure(Asset asset, SizeCode size) {
        AssetVariant existing = variantRepository.findByAssetIdAndSizeCode(asset.getId(), size).orElse(null);
        if (existing != null && Files.exists(resolve(existing))) {
            return existing;
        }

        BufferedImage source;
        boolean degraded = false;
        try {
            StorageAdapter adapter = adapterFactory.get(backendService.getEntity(asset.getBackendId()));
            try (InputStream in = adapter.openRead(asset.getStorageKey(), null)) {
                source = ImageIO.read(in);
            }
            if (source == null) {
                degraded = true;
                source = placeholder(asset);
            }
        } catch (Exception e) {
            log.debug("thumbnail decode failed asset={} reason={}", asset.getId(), e.getMessage());
            degraded = true;
            source = placeholder(asset);
        }

        int maxEdge = props.getThumb().getSizes().getOrDefault(size.name().toLowerCase(), size.maxEdge());
        BufferedImage scaled = scale(source, maxEdge);
        Path target = cachePath(asset, size);
        try {
            Files.createDirectories(target.getParent());
            ImageIO.write(toRgb(scaled), "jpg", target.toFile());
        } catch (IOException e) {
            log.warn("write thumbnail failed asset={} path={}", asset.getId(), target, e);
            throw new com.cloudalbum.common.exception.BizException(
                    com.cloudalbum.common.exception.ErrorCode.VIE_001, "缩略图写入失败");
        }

        AssetVariant variant = existing == null ? new AssetVariant() : existing;
        variant.setAssetId(asset.getId());
        variant.setSizeCode(size);
        variant.setRelPath(cacheRoot().relativize(target).toString().replace('\\', '/'));
        variant.setWidth(scaled.getWidth());
        variant.setHeight(scaled.getHeight());
        try {
            variant.setBytes(Files.size(target));
        } catch (IOException ignored) {
            variant.setBytes(null);
        }
        variant.setFileFormat("jpg");
        variant.setUpscaled(false);
        variant.setStatus(degraded ? VariantStatus.DEGRADED : VariantStatus.READY);
        variant = variantRepository.save(variant);

        List<AssetVariant> variants = variantRepository.findAll().stream()
                .filter(v -> v.getAssetId().equals(asset.getId()))
                .toList();
        boolean anyReady = variants.stream().anyMatch(v -> v.getStatus() == VariantStatus.READY);
        asset.setVariantStatus(anyReady ? VariantStatus.READY : VariantStatus.DEGRADED);
        assetRepository.save(asset);
        return variant;
    }

    public Path resolve(AssetVariant variant) {
        return cacheRoot().resolve(variant.getRelPath()).normalize();
    }

    private Path cacheRoot() {
        return Path.of(props.getCacheDir()).toAbsolutePath().normalize();
    }

    private Path cachePath(Asset asset, SizeCode size) {
        String hash = asset.getContentHash() == null ? "id-" + asset.getId() : asset.getContentHash();
        String shard = hash.length() >= 2 ? hash.substring(0, 2) : "00";
        return cacheRoot()
                .resolve(String.valueOf(asset.getBackendId()))
                .resolve(shard)
                .resolve(hash)
                .resolve(size.name().toLowerCase() + ".jpg");
    }

    private BufferedImage scale(BufferedImage source, int maxEdge) {
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= maxEdge && height <= maxEdge) {
            return source;
        }
        double ratio = Math.min((double) maxEdge / width, (double) maxEdge / height);
        int targetWidth = Math.max(1, (int) Math.round(width * ratio));
        int targetHeight = Math.max(1, (int) Math.round(height * ratio));
        BufferedImage scaled = new BufferedImage(targetWidth, targetHeight,
                source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_RGB : source.getType());
        Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            if (scaled.getType() == BufferedImage.TYPE_INT_RGB) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, targetWidth, targetHeight);
            }
            graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private BufferedImage toRgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_RGB) {
            return source;
        }
        BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, source.getWidth(), source.getHeight());
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return rgb;
    }

    private BufferedImage placeholder(Asset asset) {
        int width = asset.getWidth() == null ? 800 : Math.max(asset.getWidth(), 1);
        int height = asset.getHeight() == null ? 600 : Math.max(asset.getHeight(), 1);
        int w = Math.min(width, 800);
        int h = (int) ((double) height / width * w);
        BufferedImage image = new BufferedImage(w, Math.max(h, 1), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(0xE8, 0xEA, 0xED));
            graphics.fillRect(0, 0, w, Math.max(h, 1));
            graphics.setColor(new Color(0x9A, 0xA0, 0xA6));
            graphics.drawString(asset.isVideo() ? "视频预览暂不可用" : "图片解码暂不可用", 12, 24);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}