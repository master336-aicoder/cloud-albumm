package com.cloudalbum.common.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ByteRangeTest {

    @Test
    void parsesClosedRange() {
        ByteRange range = ByteRange.parse("bytes=0-1023", 10_000);
        assertThat(range).isNotNull();
        assertThat(range.startInclusive()).isZero();
        assertThat(range.endInclusive()).isEqualTo(1023);
        assertThat(range.length()).isEqualTo(1024);
    }

    @Test
    void parsesSuffixRange() {
        ByteRange range = ByteRange.parse("bytes=-500", 10_000);
        assertThat(range).isNotNull();
        assertThat(range.startInclusive()).isEqualTo(9500);
        assertThat(range.endInclusive()).isEqualTo(9999);
    }

    @Test
    void parsesOpenEndedAndClamps() {
        ByteRange range = ByteRange.parse("bytes=9000-99999999", 10_000);
        assertThat(range).isNotNull();
        assertThat(range.endInclusive()).isEqualTo(9999);
    }

    @Test
    void rejectsReversedAndMultiRange() {
        assertThat(ByteRange.parse("bytes=5000-1000", 10_000)).isNull();
        assertThat(ByteRange.parse("bytes=0-1,3-4", 10_000)).isNull();
    }
}