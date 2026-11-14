package com.cloudalbum.storage.adapter.mock;

import com.cloudalbum.common.util.ByteRange;
import com.cloudalbum.storage.spi.ConnectionTestResult;
import com.cloudalbum.storage.spi.ListOptions;
import com.cloudalbum.storage.spi.StorageAdapter;
import com.cloudalbum.storage.spi.StorageCapabilities;
import com.cloudalbum.storage.spi.StorageEntry;
import com.cloudalbum.storage.spi.StorageErrorCode;
import com.cloudalbum.storage.spi.StorageException;
import com.cloudalbum.storage.spi.WriteMode;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * 演示用虚拟存储：无需真实素材即可验证浏览、树与扫描链路。
 */
public class MockStorageAdapter implements StorageAdapter {

    private static final byte[] ONE_PIXEL_PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Wl2nWQAAAAASUVORK5CYII=");

    @Override
    public String protocol() {
        return "mock";
    }

    @Override
    public StorageCapabilities capabilities() {
        return StorageCapabilities.readOnly(4096);
    }

    @Override
    public ConnectionTestResult test() {
        return ConnectionTestResult.ok(0);
    }

    @Override
    public List<StorageEntry> list(String path, ListOptions options) {
        String normalized = path == null ? "" : path.replaceAll("^/+|/+$", "");
        if (normalized.isEmpty()) {
            return List.of(
                    entry("2024", true, 0),
                    entry("2025", true, 0),
                    entry("演示素材.md", false, 128, "text/markdown"));
        }
        if ("2024".equals(normalized) || "2025".equals(normalized)) {
            List<StorageEntry> items = new ArrayList<>();
            int count = "2024".equals(normalized) ? 6 : 4;
            for (int i = 1; i <= count; i++) {
                items.add(entry(normalized + "/DEMO_" + String.format("%04d", i) + ".png", false, ONE_PIXEL_PNG.length, "image/png"));
            }
            return items;
        }
        return List.of();
    }

    @Override
    public StorageEntry stat(String path) {
        String normalized = path == null ? "" : path;
        if (normalized.isEmpty() || "2024".equals(normalized) || "2025".equals(normalized)) {
            return entry(normalized, true, 0);
        }
        return entry(normalized, false, ONE_PIXEL_PNG.length, "image/png");
    }

    @Override
    public InputStream openRead(String path, ByteRange range) {
        if (range == null) {
            return new ByteArrayInputStream(ONE_PIXEL_PNG);
        }
        int start = (int) Math.min(range.startInclusive(), ONE_PIXEL_PNG.length);
        int end = (int) Math.min(range.endInclusive() + 1, ONE_PIXEL_PNG.length);
        return new ByteArrayInputStream(ONE_PIXEL_PNG, start, Math.max(0, end - start));
    }

    @Override
    public OutputStream openWrite(String path, WriteMode mode) {
        throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "mock is read-only");
    }

    @Override
    public void delete(String path) {
        throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "mock is read-only");
    }

    @Override
    public void move(String from, String to) {
        throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "mock is read-only");
    }

    @Override
    public String describe(String path) {
        return "mock:/" + (path == null ? "" : path);
    }

    @Override
    public void close() {
    }

    private StorageEntry entry(String name, boolean directory, long size) {
        return entry(name, directory, size, directory ? null : "image/png");
    }

    private StorageEntry entry(String path, boolean directory, long size, String mime) {
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        if (name.isEmpty()) {
            name = "/";
        }
        return new StorageEntry(path, name, directory, size, Instant.parse("2026-11-13T00:00:00Z"), "mock-1", mime);
    }
}