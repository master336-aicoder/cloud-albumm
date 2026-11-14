package com.cloudalbum.system.demo;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.common.task.TaskSpec;
import com.cloudalbum.common.task.TaskSubmitter;
import com.cloudalbum.library.repository.LibraryBackendRepository;
import com.cloudalbum.library.repository.LibraryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * 演示数据：生成渐变示例图（避免仓库携带二进制）并触发首次扫描。
 */
@Slf4j
@Component
@Order(10)
@RequiredArgsConstructor
public class DemoDataInitializer implements ApplicationRunner {

    private final AppProperties props;
    private final LibraryRepository libraryRepository;
    private final LibraryBackendRepository libraryBackendRepository;
    private final TaskSubmitter taskSubmitter;

    @Override
    public void run(ApplicationArguments args) {
        if (!props.getDemo().isSeed()) {
            return;
        }
        Path root = Path.of("./data/sample-photos").toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
            long count;
            try (var stream = Files.list(root)) {
                count = stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jpg")).count();
            }
            if (count < props.getDemo().getSeedCount()) {
                generate(root, props.getDemo().getSeedCount());
            }
            libraryRepository.findById(1L).ifPresent(library -> {
                if (!libraryBackendRepository.findByLibraryIdAndEnabledTrue(library.getId()).isEmpty()) {
                    var ref = taskSubmitter.submit(TaskSpec.of(com.cloudalbum.common.task.TaskType.SCAN,
                            library.getId(), null, Map.of("mode", "INCREMENTAL"),
                            "demo-initial-scan:" + library.getId(), null));
                    log.info("demo scan submitted: taskId={}", ref.taskId());
                }
            });
        } catch (Exception e) {
            log.warn("demo seed skipped: {}", e.getMessage());
        }
    }

    private void generate(Path root, int count) throws Exception {
        for (int i = 1; i <= count; i++) {
            Path target = root.resolve(String.format("DEMO_%04d.jpg", i));
            if (Files.exists(target)) {
                continue;
            }
            int width = 1200;
            int height = 800;
            BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                float hue = (i * 0.13f) % 1.0f;
                Color start = Color.getHSBColor(hue, 0.55f, 0.92f);
                Color end = Color.getHSBColor((hue + 0.18f) % 1.0f, 0.72f, 0.55f);
                graphics.setPaint(new GradientPaint(0, 0, start, width, height, end));
                graphics.fillRect(0, 0, width, height);
                graphics.setColor(new Color(255, 255, 255, 210));
                graphics.setFont(new Font("SansSerif", Font.BOLD, 64));
                graphics.drawString("CloudAlbum Demo " + i, 80, 300);
                graphics.setFont(new Font("SansSerif", Font.PLAIN, 36));
                graphics.drawString("自托管云相册 · 示例素材", 80, 370);
                graphics.setFont(new Font("SansSerif", Font.PLAIN, 28));
                graphics.drawString("2026-11-13", 80, 450);
            } finally {
                graphics.dispose();
            }
            ImageIO.write(image, "jpg", target.toFile());
        }
        log.info("demo images generated: {}", root);
    }
}