package com.cloudalbum.geo.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * 最小 PMTiles v3 读取器（gzip 内部压缩），用于本地离线瓦片服务。
 * 仅读取 header + directory + tile，不依赖外部库。
 */
public final class PMTilesReader {

    private PMTilesReader() {
    }

    public record Header(int version, long rootOffset, long rootLength, long leafOffset, long leafLength,
                         long tileDataOffset, long tileDataLength, int internalCompression, int tileCompression,
                         int tileType, int minZoom, int maxZoom, double minLon, double minLat,
                         double maxLon, double maxLat) {
    }

    public record Tile(byte[] data, String contentType) {
    }

    private record Entry(long tileId, long runLength, long offset, long length) {
    }

    public static Header readHeader(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            ByteBuffer buffer = ByteBuffer.allocate(127).order(ByteOrder.LITTLE_ENDIAN);
            int read = channel.read(buffer, 0);
            if (read < 127) {
                throw new IOException("pmtiles header too short");
            }
            buffer.flip();
            byte[] magic = new byte[7];
            buffer.get(magic);
            if (!"PMTiles".equals(new String(magic, StandardCharsets.US_ASCII))) {
                throw new IOException("not a pmtiles file");
            }
            int version = buffer.get() & 0xFF;
            long rootOffset = buffer.getLong();
            long rootLength = buffer.getLong();
            long metadataOffset = buffer.getLong();
            long metadataLength = buffer.getLong();
            long leafOffset = buffer.getLong();
            long leafLength = buffer.getLong();
            long tileDataOffset = buffer.getLong();
            long tileDataLength = buffer.getLong();
            buffer.getLong();
            buffer.getLong();
            buffer.getLong();
            buffer.get();
            int internalCompression = buffer.get() & 0xFF;
            int tileCompression = buffer.get() & 0xFF;
            int tileType = buffer.get() & 0xFF;
            int minZoom = buffer.get() & 0xFF;
            int maxZoom = buffer.get() & 0xFF;
            double minLon = buffer.getInt() / 1e7;
            double minLat = buffer.getInt() / 1e7;
            double maxLon = buffer.getInt() / 1e7;
            double maxLat = buffer.getInt() / 1e7;
            return new Header(version, rootOffset, rootLength, leafOffset, leafLength, tileDataOffset, tileDataLength,
                    internalCompression, tileCompression, tileType, minZoom, maxZoom,
                    minLon, minLat, maxLon, maxLat);
        }
    }

    public static Tile readTile(Path path, int z, int x, int y) throws IOException {
        Header header = readHeader(path);
        if (z < header.minZoom() || z > header.maxZoom()) {
            return null;
        }
        long tileId = tileId(z, x, y);
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            List<Entry> entries = readDirectory(channel, header.rootOffset(), header.rootLength(),
                    header.internalCompression());
            Entry entry = find(entries, tileId);
            if (entry == null) {
                return null;
            }
            for (int depth = 0; depth < 3 && entry.runLength() == 0; depth++) {
                // leaf directory 的 offset 相对于 leaf 区起点，而非 tile 数据区
                entries = readDirectory(channel, header.leafOffset() + entry.offset(), entry.length(),
                        header.internalCompression());
                entry = find(entries, tileId);
                if (entry == null) {
                    return null;
                }
            }
            if (entry.runLength() == 0 || entry.length() == 0) {
                return null;
            }
            byte[] raw = readRange(channel, header.tileDataOffset() + entry.offset(), entry.length());
            if (raw.length == 0) {
                return null;
            }
            byte[] data = switch (header.tileCompression()) {
                case 1 -> raw;
                case 2 -> gunzip(raw);
                default -> throw new IOException("unsupported tile compression: " + header.tileCompression());
            };
            return new Tile(data, contentType(header.tileType()));
        }
    }

    private static Entry find(List<Entry> entries, long tileId) {
        Entry candidate = null;
        for (Entry entry : entries) {
            if (entry.tileId() > tileId) {
                break;
            }
            candidate = entry;
        }
        if (candidate == null) {
            return null;
        }
        if (candidate.runLength() == 0) {
            return candidate;
        }
        return tileId < candidate.tileId() + candidate.runLength() ? candidate : null;
    }

    private static long tileId(int z, int x, int y) {
        long n = 1L << z;
        long acc = ((1L << (2 * z)) - 1) / 3;
        return acc + x * n + y;
    }

    private static List<Entry> readDirectory(FileChannel channel, long offset, long length, int compression)
            throws IOException {
        byte[] raw = readRange(channel, offset, length);
        byte[] data = compression == 2 ? gunzip(raw) : raw;
        List<Entry> entries = new ArrayList<>();
        int[] pos = {0};
        long count = readVarint(data, pos);
        long lastId = 0;
        for (long i = 0; i < count; i++) {
            lastId += readVarint(data, pos);
            long runLength = readVarint(data, pos);
            long entryLength = readVarint(data, pos);
            long entryOffset = readVarint(data, pos);
            entries.add(new Entry(lastId, runLength, entryOffset, entryLength));
        }
        return entries;
    }

    private static long readVarint(byte[] data, int[] pos) {
        long result = 0;
        int shift = 0;
        while (true) {
            int b = data[pos[0]++] & 0xFF;
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                break;
            }
            shift += 7;
            if (shift > 63) {
                throw new IllegalArgumentException("varint too long");
            }
        }
        return result;
    }

    private static byte[] readRange(FileChannel channel, long offset, long length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate((int) length);
        int read = 0;
        while (read < length) {
            int n = channel.read(buffer, offset + read);
            if (n < 0) {
                break;
            }
            read += n;
        }
        buffer.flip();
        byte[] data = new byte[buffer.remaining()];
        buffer.get(data);
        return data;
    }

    private static byte[] gunzip(byte[] raw) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new java.io.ByteArrayInputStream(raw));
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            gzip.transferTo(out);
            return out.toByteArray();
        }
    }

    private static String contentType(int tileType) {
        return switch (tileType) {
            case 1 -> "application/vnd.mapbox-vector-tile";
            case 2 -> "image/png";
            case 3 -> "image/jpeg";
            case 4 -> "image/webp";
            case 5 -> "image/avif";
            default -> "application/octet-stream";
        };
    }
}