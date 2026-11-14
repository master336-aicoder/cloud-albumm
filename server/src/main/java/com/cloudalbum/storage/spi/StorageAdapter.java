package com.cloudalbum.storage.spi;

import java.io.InputStream;
import java.io.OutputStream;

/**
 * 存储适配器统一契约（08 §4.1）。协议差异在实现内消化，业务层只依赖本接口。
 */
public interface StorageAdapter extends AutoCloseable {

    String protocol();

    StorageCapabilities capabilities();

    ConnectionTestResult test();

    java.util.List<StorageEntry> list(String path, ListOptions options) throws StorageException;

    StorageEntry stat(String path) throws StorageException;

    InputStream openRead(String path, com.cloudalbum.common.util.ByteRange range) throws StorageException;

    OutputStream openWrite(String path, WriteMode mode) throws StorageException;

    void delete(String path) throws StorageException;

    void move(String from, String to) throws StorageException;

    String describe(String path);

    @Override
    void close();
}