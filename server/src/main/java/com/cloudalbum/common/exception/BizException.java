package com.cloudalbum.common.exception;

import lombok.Getter;

/**
 * 业务异常：携带归一化错误码、可展示消息、上下文数据与可选 Retry-After。
 */
@Getter
public class BizException extends RuntimeException {

    private final ErrorCode errorCode;
    private final Object data;
    private final Long retryAfterSeconds;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.getDefaultMessage(), null, null);
    }

    public BizException(ErrorCode errorCode, String message) {
        this(errorCode, message, null, null);
    }

    public BizException(ErrorCode errorCode, String message, Object data) {
        this(errorCode, message, data, null);
    }

    public BizException(ErrorCode errorCode, String message, Object data, Long retryAfterSeconds) {
        super(message);
        this.errorCode = errorCode;
        this.data = data;
        this.retryAfterSeconds = retryAfterSeconds;
    }
}