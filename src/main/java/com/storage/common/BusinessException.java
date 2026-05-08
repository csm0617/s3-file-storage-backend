package com.storage.common;

import lombok.Getter;

/**
 * 业务异常
 * <p>
 * 用于业务逻辑中可预见的错误场景，携带错误码和错误信息。
 * 由 GlobalExceptionHandler 统一捕获并转换为标准响应格式。
 * </p>
 */
@Getter
public class BusinessException extends RuntimeException {

    /** 错误码 */
    private final int code;

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
    }
}
