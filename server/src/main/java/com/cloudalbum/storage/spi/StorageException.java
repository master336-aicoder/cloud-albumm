package com.cloudalbum.storage.spi;

import com.cloudalbum.common.exception.BizException;
import com.cloudalbum.common.exception.ErrorCode;

import java.util.Map;

/**
 * 存储异常：对外统一映射为 CA-STO-xxx，协议原文只进日志/诊断字段。
 */
public class StorageException extends BizException {

    private final StorageErrorCode storageCode;
    private final boolean retryable;
    private final String protocolDetail;

    public StorageException(StorageErrorCode storageCode, boolean retryable, String protocolDetail) {
        super(map(storageCode), userMessage(storageCode),
                Map.of("storageCode", storageCode.name(), "retryable", retryable));
        this.storageCode = storageCode;
        this.retryable = retryable;
        this.protocolDetail = protocolDetail;
    }

    public StorageErrorCode storageCode() {
        return storageCode;
    }

    public boolean retryable() {
        return retryable;
    }

    public String protocolDetail() {
        return protocolDetail;
    }

    private static ErrorCode map(StorageErrorCode code) {
        return switch (code) {
            case NOT_FOUND -> ErrorCode.STO_007;
            case ALREADY_EXISTS -> ErrorCode.COM_006;
            case PERMISSION_DENIED -> ErrorCode.COM_004;
            case PATH_INVALID -> ErrorCode.STO_008;
            case AUTH_FAILED -> ErrorCode.STO_003;
            case CONNECT_TIMEOUT -> ErrorCode.STO_009;
            case IO_ERROR -> ErrorCode.STO_002;
            case PROTOCOL_UNSUPPORTED -> ErrorCode.STO_005;
            case QUOTA_EXCEEDED -> ErrorCode.SYS_008;
            case RATE_LIMITED -> ErrorCode.COM_008;
            case UNKNOWN -> ErrorCode.STO_002;
        };
    }

    private static String userMessage(StorageErrorCode code) {
        return switch (code) {
            case NOT_FOUND -> "目录或文件不存在";
            case ALREADY_EXISTS -> "目标已存在";
            case PERMISSION_DENIED -> "无权访问该路径";
            case PATH_INVALID -> "路径非法（越界或包含非法字符）";
            case AUTH_FAILED -> "存储认证失败";
            case CONNECT_TIMEOUT -> "存储连接超时";
            case IO_ERROR -> "存储读写失败";
            case PROTOCOL_UNSUPPORTED -> "协议不支持该操作";
            case QUOTA_EXCEEDED -> "存储空间不足";
            case RATE_LIMITED -> "存储端限流，请稍后重试";
            case UNKNOWN -> "存储操作失败";
        };
    }
}