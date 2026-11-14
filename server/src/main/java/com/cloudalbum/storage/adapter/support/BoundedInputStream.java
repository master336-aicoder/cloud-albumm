package com.cloudalbum.storage.adapter.support;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.Consumer;

/**
 * 限定读取长度的输入流：用于 Range 读或协议分块读，close 时释放底层资源。
 */
public final class BoundedInputStream extends FilterInputStream {

    private long remaining;
    private final Consumer<InputStream> onClose;

    public BoundedInputStream(InputStream delegate, long length, Consumer<InputStream> onClose) {
        super(delegate);
        this.remaining = Math.max(0, length);
        this.onClose = onClose;
    }

    public static BoundedInputStream of(InputStream delegate, long length) {
        return new BoundedInputStream(delegate, length, null);
    }

    @Override
    public int read() throws IOException {
        if (remaining <= 0) {
            return -1;
        }
        int value = super.read();
        if (value >= 0) {
            remaining--;
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (remaining <= 0) {
            return -1;
        }
        int read = super.read(buffer, offset, (int) Math.min(length, remaining));
        if (read > 0) {
            remaining -= read;
        }
        return read;
    }

    @Override
    public long skip(long count) throws IOException {
        long skipped = super.skip(Math.min(count, remaining));
        remaining -= Math.max(0, skipped);
        return skipped;
    }

    @Override
    public int available() throws IOException {
        return (int) Math.min(super.available(), remaining);
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        try {
            super.close();
        } catch (IOException e) {
            failure = e;
        }
        if (onClose != null) {
            try {
                onClose.accept(in);
            } catch (RuntimeException ignored) {
                // 释放阶段的异常不覆盖读取结果
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}