package com.cloudalbum.common.util;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** 512-d 人脸向量编解码与余弦相似度（float32 小端 BLOB）。 */
public final class FloatVectorCodec {

    private FloatVectorCodec() {
    }

    public static float[] normalize(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += v * v;
        }
        double norm = Math.sqrt(sum);
        if (norm < 1e-9) {
            return vector;
        }
        float[] out = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            out[i] = (float) (vector[i] / norm);
        }
        return out;
    }

    public static byte[] encode(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (float v : vector) {
            buffer.putFloat(v);
        }
        return buffer.array();
    }

    public static float[] decode(byte[] bytes) {
        if (bytes == null || bytes.length < Float.BYTES) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] out = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < out.length; i++) {
            out[i] = buffer.getFloat();
        }
        return out;
    }

    public static double cosine(byte[] a, byte[] b) {
        float[] va = decode(a);
        float[] vb = decode(b);
        return cosine(va, vb);
    }

    public static double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) {
            return -1;
        }
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na < 1e-9 || nb < 1e-9) {
            return -1;
        }
        return dot / Math.sqrt(na * nb);
    }

    /** 增量中心：normalize((old * n + v) / (n + 1))。 */
    public static float[] updateCentroid(byte[] oldCentroid, int count, float[] vector) {
        float[] old = decode(oldCentroid);
        if (old == null || old.length != vector.length || count <= 0) {
            return normalize(vector);
        }
        float[] merged = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            merged[i] = (old[i] * count + vector[i]) / (count + 1f);
        }
        return normalize(merged);
    }
}