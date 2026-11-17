package com.cloudalbum.system;

import com.cloudalbum.common.config.AppProperties;
import com.cloudalbum.system.diagnostics.PathMasker;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PathMaskerTest {

    private PathMasker masker() {
        AppProperties props = new AppProperties();
        props.setCacheDir("D:/fake/data/cache");
        return new PathMasker(props);
    }

    @Test
    void masksPathInsideDataRoot() {
        String masked = masker().maskPath(Path.of("D:/fake/data/uploads/photos/photo.jpg"));

        assertThat(masked).isEqualTo("<数据根>/uploads/photos/photo.jpg");
        assertThat(masked).doesNotContain("D:", "Users", "/home/");
    }

    @Test
    void masksPathOutsideDataRootToFileName() {
        String masked = masker().maskPath(Path.of("D:/other/secret/file.txt"));

        assertThat(masked).isEqualTo("<数据根>/file.txt");
        assertThat(masked).doesNotContain("other", "secret");
    }

    @Test
    void masksConnectionAndErrorText() {
        PathMasker masker = masker();

        assertThat(masker.maskText("smb://host/share")).isEqualTo("连接失败");
        assertThat(masker.maskText("SocketTimeoutException: read timed out")).isEqualTo("连接超时");
        assertThat(masker.maskText("Connection refused")).isEqualTo("连接被拒绝");
        assertThat(masker.maskText("401 unauthorized")).isEqualTo("认证失败");
        assertThat(masker.maskText("s3://bucket/key")).isEqualTo("连接失败");
    }
}