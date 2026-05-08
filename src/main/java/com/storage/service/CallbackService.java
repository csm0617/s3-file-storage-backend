package com.storage.service;

import com.storage.entity.FileEntity;

/**
 * 回调通知服务
 * <p>
 * 上传完成后，若 file 记录中 callback_url 非空，异步发送 HTTP POST 请求通知调用方。
 * 失败时重试最多 3 次（指数退避）。
 * </p>
 */
public interface CallbackService {

    /**
     * 发送上传完成回调通知
     *
     * @param file 已完成的文件实体
     */
    void notifyCallback(FileEntity file);
}
