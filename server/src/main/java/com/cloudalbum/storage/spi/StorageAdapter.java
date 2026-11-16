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

    /** 创建目录（对象存储为 0 字节占位 key）。默认不支持，由支持写入的适配器覆盖。 */
    default void mkdir(String path) throws StorageException {
        throw new StorageException(StorageErrorCode.PROTOCOL_UNSUPPORTED, false, "该协议不支持创建目录");
    }

    void move(String from, String to) throws StorageException;

    String describe(String path);

    @Override
    void close();
}