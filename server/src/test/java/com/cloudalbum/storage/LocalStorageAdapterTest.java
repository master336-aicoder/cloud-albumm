package com.cloudalbum.storage;

import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.storage.adapter.local.LocalFileSystemAdapter;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocalStorageAdapterTest {

    @TempDir
    Path tempDir;

    @Test
    void listsStatAndReadsRange() throws Exception {
        Files.writeString(tempDir.resolve("a.txt"), "hello-cloudalbum", StandardCharsets.UTF_8);
        Files.createDirectory(tempDir.resolve("2024"));

        LocalFileSystemAdapter adapter = new LocalFileSystemAdapter(tempDir.toString());
        List<StorageEntry> entries = adapter.list("", new ListOptions(10, null, false));
        assertThat(entries).extracting(StorageEntry::name).contains("a.txt", "2024");

        StorageEntry stat = adapter.stat("a.txt");
        assertThat(stat.directory()).isFalse();
        assertThat(stat.size()).isEqualTo(16);

        try (var in = adapter.openRead("a.txt", new ByteRange(0, 4))) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("hello");
        }
        assertThat(adapter.test().ok()).isTrue();
    }

    @Test
    void rejectsTraversal() {
        LocalFileSystemAdapter adapter = new LocalFileSystemAdapter(tempDir.toString());
        try {
            adapter.stat("../outside.txt");
        } catch (Exception e) {
            assertThat(e).hasMessageContaining("路径");
        }
    }
}