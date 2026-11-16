package com.cloudalbum.geo.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PMTilesReaderTest {

    private static final byte[] PNG = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52
    };

    @Test
    void readsHeaderAndTileFromMinimalArchive(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("tiny.pmtiles");
        Files.write(file, buildMinimalPmtiles());

        PMTilesReader.Header header = PMTilesReader.readHeader(file);
        assertThat(header.version()).isEqualTo(3);
        assertThat(header.minZoom()).isZero();
        assertThat(header.maxZoom()).isZero();
        assertThat(header.tileType()).isEqualTo(2);

        PMTilesReader.Tile tile = PMTilesReader.readTile(file, 0, 0, 0);
        assertThat(tile).isNotNull();
        assertThat(tile.contentType()).isEqualTo("image/png");
        assertThat(tile.data()).isEqualTo(PNG);

        assertThat(PMTilesReader.readTile(file, 1, 0, 0)).isNull();
    }

    static byte[] buildMinimalPmtiles() throws Exception {
        ByteArrayOutputStream dirRaw = new ByteArrayOutputStream();
        dirRaw.write(1);                 // entries
        writeVarint(dirRaw, 0);          // tileId delta (0)
        writeVarint(dirRaw, 1);          // runLength
        writeVarint(dirRaw, PNG.length); // length
        writeVarint(dirRaw, 0);          // offset
        byte[] dirGz = gzip(dirRaw.toByteArray());

        ByteBuffer header = ByteBuffer.allocate(127).order(ByteOrder.LITTLE_ENDIAN);
        header.put("PMTiles".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        header.put((byte) 3);
        header.putLong(127);                       // root offset
        header.putLong(dirGz.length);              // root length
        header.putLong(0);                         // metadata offset
        header.putLong(0);                         // metadata length
        header.putLong(0);                         // leaf offset
        header.putLong(0);                         // leaf length
        header.putLong(127L + dirGz.length);       // tile data offset
        header.putLong(PNG.length);                // tile data length
        header.putLong(1);                         // addressed tiles
        header.putLong(1);                         // tile entries
        header.putLong(1);                         // tile contents
        header.put((byte) 0);                      // clustered
        header.put((byte) 2);                      // internal compression gzip
        header.put((byte) 1);                      // tile compression none
        header.put((byte) 2);                      // tile type png
        header.put((byte) 0);                      // min zoom
        header.put((byte) 0);                      // max zoom
        header.putInt(-1800000000);                // min lon
        header.putInt(-850000000);                 // min lat
        header.putInt(1800000000);                 // max lon
        header.putInt(850000000);                  // max lat
        header.put((byte) 0);                      // center zoom
        header.putInt(0);
        header.putInt(0);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header.array());
        out.write(dirGz);
        out.write(PNG);
        return out.toByteArray();
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        while (true) {
            int b = (int) (value & 0x7F);
            value >>>= 7;
            if (value == 0) {
                out.write(b);
                return;
            }
            out.write(b | 0x80);
        }
    }

    private static byte[] gzip(byte[] raw) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(raw);
        }
        return out.toByteArray();
    }
}