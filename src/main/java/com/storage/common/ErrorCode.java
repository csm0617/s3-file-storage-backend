package com.storage.common;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 业务错误码枚举
 * <p>
 * 错误码分段：
 * - 1xxxx：业务错误
 * - 2xxxx：系统错误
 * </p>
 */
@Getter
@AllArgsConstructor
public enum ErrorCode {

    SUCCESS(0, "成功"),
    FILE_NOT_FOUND(10001, "文件不存在"),
    FILE_ALREADY_EXISTS(10002, "文件已存在"),
    UPLOAD_NOT_FOUND(10003, "上传任务不存在"),
    INVALID_PART_NUMBER(10004, "分片序号不合法"),
    PARTS_NOT_COMPLETE(10005, "分片未全部上传完成"),
    UPLOAD_EXPIRED_OR_COMPLETED(10006, "上传已过期或已完成"),
    FILE_UPLOADING(10008, "文件上传中，不允许此操作"),
    INVALID_PARAM(10009, "参数不合法"),
    S3_ERROR(20001, "S3 操作失败"),
    DB_ERROR(20002, "数据库操作失败"),
    CALLBACK_ERROR(20003, "回调通知失败");

    private final int code;
    private final String message;
}
