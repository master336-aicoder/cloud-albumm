package com.cloudalbum.share.service;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.indexing.thumbnail.ThumbnailService;
import com.cloudalbum.library.domain.Asset;
import com.cloudalbum.library.domain.SizeCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

/** 分享水印：右下角署名 + 日期，结果按 share/asset 缓存，不重复合成。 */
@Service
@RequiredArgsConstructor
public class WatermarkService {

    private final ThumbnailService thumbnailService;
    private final AppProperties props;

    public Path compose(Long shareId, Asset asset, String ownerName) {
        Path target = cacheRoot().resolve(String.valueOf(shareId)).resolve(asset.getId() + ".jpg");
        if (Files.exists(target)) {
            return target;
        }
        try {
            var variant = thumbnailService.ensure(asset, SizeCode.M);
            Path source = thumbnailService.resolve(variant);
            BufferedImage image = ImageIO.read(source.toFile());
            if (image == null) {
                return source;
            }
            BufferedImage canvas = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = canvas.createGraphics();
            try {
                graphics.drawImage(image, 0, 0, null);
                String text = (ownerName == null ? "" : ownerName + " · ") + LocalDate.now();
                graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN,
                        Math.max(14, canvas.getWidth() / 40)));
                int textWidth = graphics.getFontMetrics().stringWidth(text);
                int x = Math.max(8, canvas.getWidth() - textWidth - 16);
                int y = Math.max(24, canvas.getHeight() - 16);
                graphics.setColor(new Color(0, 0, 0, 110));
                graphics.fillRect(x - 6, y - graphics.getFontMetrics().getAscent() - 4,
                        textWidth + 12, graphics.getFontMetrics().getHeight() + 2);
                graphics.setColor(Color.WHITE);
                graphics.drawString(text, x, y);
            } finally {
                graphics.dispose();
            }
            Files.createDirectories(target.getParent());
            ImageIO.write(canvas, "jpg", target.toFile());
            return target;
        } catch (Exception e) {
            try {
                return thumbnailService.resolve(thumbnailService.ensure(asset, SizeCode.M));
            } catch (Exception ignored) {
                throw new com.cloudalbum.common.exception.BizException(
                        com.cloudalbum.common.exception.ErrorCode.VIE_001);
            }
        }
    }

    private Path cacheRoot() {
        return Path.of(props.getCacheDir()).toAbsolutePath().normalize().resolve("watermark");
    }
}