package com.storage.common;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 统一响应封装
 * <p>
 * 所有 API 响应均使用此格式，包含 code、message、data 三个字段。
 * code=0 表示成功，非 0 表示错误。
 * </p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Result<T> {

    /** 响应码（0-成功，非 0-错误） */
    private int code;

    /** 响应消息 */
    private String message;

    /** 响应数据 */
    private T data;

    /** 成功响应（带数据） */
    public static <T> Result<T> success(T data) {
        return new Result<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), data);
    }

    /** 成功响应（无数据） */
    public static <T> Result<T> success() {
        return success(null);
    }

    /** 错误响应（自定义错误码和消息） */
    public static <T> Result<T> error(int code, String message) {
        return new Result<>(code, message, null);
    }

    /** 错误响应（使用 ErrorCode 枚举） */
    public static <T> Result<T> error(ErrorCode errorCode) {
        return new Result<>(errorCode.getCode(), errorCode.getMessage(), null);
    }
}
