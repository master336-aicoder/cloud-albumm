package com.cloudalbum.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class FloatVectorCodecTest {

    @Test
    void encodeDecodeRoundTrip() {
        float[] vector = {0.1f, -0.25f, 0.5f, 0.75f};
        float[] decoded = FloatVectorCodec.decode(FloatVectorCodec.encode(vector));
        assertThat(decoded).containsExactly(vector);
    }

    @Test
    void normalizeMakesUnitLength() {
        float[] normalized = FloatVectorCodec.normalize(new float[]{3f, 4f});
        double norm = Math.sqrt(normalized[0] * normalized[0] + normalized[1] * normalized[1]);
        assertThat(norm).isCloseTo(1.0, within(1e-6));
        assertThat(FloatVectorCodec.cosine(normalized, normalized)).isCloseTo(1.0, within(1e-6));
    }

    @Test
    void updateCentroidMovesTowardNewVector() {
        byte[] old = FloatVectorCodec.encode(new float[]{1f, 0f});
        float[] updated = FloatVectorCodec.updateCentroid(old, 1, new float[]{0f, 1f});
        assertThat(updated[0]).isGreaterThan(0f);
        assertThat(updated[1]).isGreaterThan(0f);
        assertThat(FloatVectorCodec.cosine(updated, new float[]{1f, 0f})).isLessThan(1.0);
    }
}