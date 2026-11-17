package com.cloudalbum.ai.face;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import com.cloudalbum.common.util.FloatVectorCodec;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * 本地 ONNX 人脸引擎：YuNet 检测 + MobileFaceNet 特征（CPU）。
 * 模型缺失时 {@link #available()} 为 false，调用方降级。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OnnxFaceEngine {

    private static final int DETECT_SIZE = 640;
    private static final int EMBED_SIZE = 112;
    private static final float MIN_SCORE = 0.5f;
    private static final float NMS_IOU = 0.3f;

    private final ModelRegistry registry;
    private final FaceEngineStatus engineStatus;

    private FaceSessionFactory sessionFactory = new OrtSessionFactory();
    private final ReentrantReadWriteLock sessionLock = new ReentrantReadWriteLock();
    private volatile FaceSessionFactory.Sessions sessions;

    @PostConstruct
    public void init() {
        if (!registry.available()) {
            engineStatus.markSkipped();
            return;
        }
        try {
            reload();
            log.info("face engine ready: version={}", registry.version());
        } catch (Exception e) {
            engineStatus.markFailed(e);
            log.warn("face engine init failed: category={}", engineStatus.snapshot().failureCategory());
        }
    }

    /** 锁外新建 → 写锁内交换 → 写锁内关闭旧会话；失败不触碰旧快照。 */
    public void reload() throws Exception {
        FaceSessionFactory.Sessions created = sessionFactory.create(registry);
        FaceSessionFactory.Sessions old;
        sessionLock.writeLock().lock();
        try {
            old = sessions;
            sessions = created;
        } finally {
            sessionLock.writeLock().unlock();
        }
        if (old != null) {
            old.close();
        }
        engineStatus.markReady();
    }

    /** 安装前释放文件句柄；是否 reattach 由调用方决定。 */
    public void detachForInstall() {
        FaceSessionFactory.Sessions old;
        sessionLock.writeLock().lock();
        try {
            old = sessions;
            sessions = null;
        } finally {
            sessionLock.writeLock().unlock();
        }
        if (old != null) {
            old.close();
        }
        engineStatus.markSkipped();
    }

    public boolean available() {
        return sessions != null;
    }

    /** 测试钩子：仅同包可见，用于注入假会话工厂。 */
    void useSessionFactory(FaceSessionFactory factory) {
        this.sessionFactory = factory;
    }

    public String version() {
        return registry.version();
    }

    public List<Detection> detect(BufferedImage source) {
        FaceSessionFactory.Sessions snapshot = sessions;
        if (snapshot == null) {
            return List.of();
        }
        int w = source.getWidth();
        int h = source.getHeight();
        double scale = Math.min((double) DETECT_SIZE / w, (double) DETECT_SIZE / h);
        int nw = Math.max(1, (int) Math.round(w * scale));
        int nh = Math.max(1, (int) Math.round(h * scale));
        int padX = (DETECT_SIZE - nw) / 2;
        int padY = (DETECT_SIZE - nh) / 2;

        BufferedImage canvas = new BufferedImage(DETECT_SIZE, DETECT_SIZE, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D graphics = canvas.createGraphics();
        graphics.setColor(new Color(114, 114, 114));
        graphics.fillRect(0, 0, DETECT_SIZE, DETECT_SIZE);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(source, padX, padY, nw, nh, null);
        graphics.dispose();

        float[] data = new float[3 * DETECT_SIZE * DETECT_SIZE];
        for (int yy = 0; yy < DETECT_SIZE; yy++) {
            for (int xx = 0; xx < DETECT_SIZE; xx++) {
                int rgb = canvas.getRGB(xx, yy);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                int idx = yy * DETECT_SIZE + xx;
                data[idx] = b;
                data[DETECT_SIZE * DETECT_SIZE + idx] = g;
                data[2 * DETECT_SIZE * DETECT_SIZE + idx] = r;
            }
        }

        String inputName = snapshot.detect().getInputNames().iterator().next();
        try (OnnxTensor tensor = OnnxTensor.createTensor(snapshot.env(), FloatBuffer.wrap(data),
                new long[]{1, 3, DETECT_SIZE, DETECT_SIZE});
             OrtSession.Result result = snapshot.detect().run(Map.of(inputName, tensor))) {
            List<Detection> raw = snapshot.detect().getOutputNames().contains("bbox_8")
                    ? parseScrfd(result, padX, padY, scale)
                    : parseSingle(result, padX, padY, scale);
            return nms(raw).stream().limit(10).toList();
        } catch (Exception e) {
            log.debug("face detect failed: {}", e.getMessage());
            return List.of();
        }
    }

    /** SCRFD 多尺度输出适配（cls/obj/bbox/kps × stride 8/16/32）。 */
    private List<Detection> parseScrfd(OrtSession.Result result, int padX, int padY, double scale) throws Exception {
        List<Detection> raw = new ArrayList<>();
        for (int stride : new int[]{8, 16, 32}) {
            float[][][] cls = (float[][][]) result.get("cls_" + stride).orElseThrow().getValue();
            float[][][] obj = (float[][][]) result.get("obj_" + stride).orElseThrow().getValue();
            float[][][] bbox = (float[][][]) result.get("bbox_" + stride).orElseThrow().getValue();
            float[][][] kps = (float[][][]) result.get("kps_" + stride).orElseThrow().getValue();
            int grid = DETECT_SIZE / stride;
            int index = 0;
            for (int gy = 0; gy < grid; gy++) {
                for (int gx = 0; gx < grid; gx++, index++) {
                    float score = cls[0][index][0] * sigmoid(obj[0][index][0]);
                    if (score < MIN_SCORE) {
                        continue;
                    }
                    float cx = gx * stride + stride / 2f;
                    float cy = gy * stride + stride / 2f;
                    float left = bbox[0][index][0] * stride;
                    float top = bbox[0][index][1] * stride;
                    float right = bbox[0][index][2] * stride;
                    float bottom = bbox[0][index][3] * stride;
                    float x1 = (cx - left - padX) / (float) scale;
                    float y1 = (cy - top - padY) / (float) scale;
                    float x2 = (cx + right - padX) / (float) scale;
                    float y2 = (cy + bottom - padY) / (float) scale;
                    float[] landmarks = new float[10];
                    for (int i = 0; i < 5; i++) {
                        landmarks[i * 2] = (cx + kps[0][index][i * 2] * stride - padX) / (float) scale;
                        landmarks[i * 2 + 1] = (cy + kps[0][index][i * 2 + 1] * stride - padY) / (float) scale;
                    }
                    raw.add(new Detection(x1, y1, x2 - x1, y2 - y1, score, landmarks));
                }
            }
        }
        return raw;
    }

    /** 兼容单输出模型：[1, N, x, y, w, h, landmarks(10), score]。 */
    private List<Detection> parseSingle(OrtSession.Result result, int padX, int padY, double scale) throws Exception {
        Object value = result.get(0).getValue();
        if (!(value instanceof float[][][] batches) || batches.length == 0) {
            return List.of();
        }
        List<Detection> raw = new ArrayList<>();
        for (float[] row : batches[0]) {
            if (row.length < 15 || row[14] < MIN_SCORE) {
                continue;
            }
            float x = (row[0] - padX) / (float) scale;
            float y = (row[1] - padY) / (float) scale;
            float bw = row[2] / (float) scale;
            float bh = row[3] / (float) scale;
            float[] landmarks = new float[10];
            for (int i = 0; i < 10; i++) {
                landmarks[i * 2] = (row[4 + i * 2] - padX) / (float) scale;
                landmarks[i * 2 + 1] = (row[4 + i * 2 + 1] - padY) / (float) scale;
            }
            raw.add(new Detection(x, y, bw, bh, row[14], landmarks));
        }
        return raw;
    }

    private static float sigmoid(float value) {
        return (float) (1.0 / (1.0 + Math.exp(-value)));
    }

    /** 5 点对齐到 112×112（ArcFace 模板）。 */
    public BufferedImage align(BufferedImage source, float[] landmarks) {
        BufferedImage out = new BufferedImage(EMBED_SIZE, EMBED_SIZE, BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D graphics = out.createGraphics();
        graphics.setColor(new Color(127, 127, 127));
        graphics.fillRect(0, 0, EMBED_SIZE, EMBED_SIZE);
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        if (landmarks != null && landmarks.length >= 10) {
            double srcEyeX = (landmarks[0] + landmarks[2]) / 2.0;
            double srcEyeY = (landmarks[1] + landmarks[3]) / 2.0;
            double srcMouthX = (landmarks[6] + landmarks[8]) / 2.0;
            double srcMouthY = (landmarks[7] + landmarks[9]) / 2.0;
            double srcDist = Math.hypot(srcMouthX - srcEyeX, srcMouthY - srcEyeY);
            if (srcDist > 1e-3) {
                double scale = 40.7 / srcDist;
                double theta = Math.atan2(srcMouthY - srcEyeY, srcMouthX - srcEyeX) - Math.PI / 2;
                AffineTransform transform = new AffineTransform();
                transform.translate(56, 51.6);
                transform.rotate(theta);
                transform.scale(scale, scale);
                transform.translate(-srcEyeX, -srcEyeY);
                graphics.drawImage(source, transform, null);
            }
        }
        graphics.dispose();
        return out;
    }

    public byte[] embed(BufferedImage aligned) {
        FaceSessionFactory.Sessions snapshot = sessions;
        if (snapshot == null) {
            return null;
        }
        float[] input = new float[3 * EMBED_SIZE * EMBED_SIZE];
        int plane = EMBED_SIZE * EMBED_SIZE;
        for (int yy = 0; yy < EMBED_SIZE; yy++) {
            for (int xx = 0; xx < EMBED_SIZE; xx++) {
                int rgb = aligned.getRGB(xx, yy);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                int idx = yy * EMBED_SIZE + xx;
                input[idx] = (r - 127.5f) / 128f;
                input[plane + idx] = (g - 127.5f) / 128f;
                input[2 * plane + idx] = (b - 127.5f) / 128f;
            }
        }
        String inputName = snapshot.embed().getInputNames().iterator().next();
        try (OnnxTensor tensor = OnnxTensor.createTensor(snapshot.env(), FloatBuffer.wrap(input),
                new long[]{1, 3, EMBED_SIZE, EMBED_SIZE});
             OrtSession.Result result = snapshot.embed().run(Map.of(inputName, tensor))) {
            Object value = result.get(0).getValue();
            float[] vector = toVector(value);
            return vector == null ? null : FloatVectorCodec.encode(FloatVectorCodec.normalize(vector));
        } catch (Exception e) {
            log.debug("face embed failed: {}", e.getMessage());
            return null;
        }
    }

    private static float[] toVector(Object value) {
        if (value instanceof float[][] matrix && matrix.length > 0) {
            return matrix[0];
        }
        if (value instanceof float[] flat) {
            return flat;
        }
        return null;
    }

    private static List<Detection> nms(List<Detection> detections) {
        List<Detection> sorted = new ArrayList<>(detections);
        sorted.sort(Comparator.comparingDouble(Detection::score).reversed());
        List<Detection> kept = new ArrayList<>();
        for (Detection candidate : sorted) {
            boolean overlap = false;
            for (Detection chosen : kept) {
                if (iou(candidate, chosen) > NMS_IOU) {
                    overlap = true;
                    break;
                }
            }
            if (!overlap) {
                kept.add(candidate);
            }
        }
        return kept;
    }

    private static float iou(Detection a, Detection b) {
        float x1 = Math.max(a.x(), b.x());
        float y1 = Math.max(a.y(), b.y());
        float x2 = Math.min(a.x() + a.w(), b.x() + b.w());
        float y2 = Math.min(a.y() + a.h(), b.y() + b.h());
        float inter = Math.max(0, x2 - x1) * Math.max(0, y2 - y1);
        float union = a.w() * a.h() + b.w() * b.h() - inter;
        return union <= 0 ? 0 : inter / union;
    }


    public static BufferedImage readImage(InputStream in) {
        try {
            return ImageIO.read(in);
        } catch (Exception e) {
            return null;
        }
    }

    public record Detection(float x, float y, float w, float h, float score, float[] landmarks) {
    }
}