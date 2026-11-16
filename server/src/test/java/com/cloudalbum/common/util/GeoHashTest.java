package com.cloudalbum.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GeoHashTest {

    @Test
    void encodesBeijingWithExpectedPrefix() {
        String hash = GeoHash.encode(39.9042, 116.4074, 5);
        assertThat(hash).hasSize(5).startsWith("wx4g");
    }

    @Test
    void decodedBoundsContainOriginalPoint() {
        double lat = 31.2304;
        double lon = 121.4737;
        String hash = GeoHash.encode(lat, lon, 6);
        double[] bounds = GeoHash.decodeBounds(hash);
        assertThat(bounds[0]).isLessThanOrEqualTo(lat);
        assertThat(bounds[2]).isGreaterThanOrEqualTo(lat);
        assertThat(bounds[1]).isLessThanOrEqualTo(lon);
        assertThat(bounds[3]).isGreaterThanOrEqualTo(lon);
    }

    @Test
    void precisionFollowsZoom() {
        assertThat(GeoHash.precisionForZoom(3)).isEqualTo(3);
        assertThat(GeoHash.precisionForZoom(6)).isEqualTo(4);
        assertThat(GeoHash.precisionForZoom(9)).isEqualTo(5);
        assertThat(GeoHash.precisionForZoom(12)).isEqualTo(6);
        assertThat(GeoHash.precisionForZoom(15)).isEqualTo(7);
    }
}