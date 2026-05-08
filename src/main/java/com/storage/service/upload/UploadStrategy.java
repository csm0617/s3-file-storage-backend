package com.storage.service.upload;

import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.dto.response.UploadInitResponse;
import org.springframework.web.multipart.MultipartFile;

/**
 * 上传策略接口
 * <p>
 * 使用策略模式分离代理上传和预签名上传两种上传模式的核心逻辑。
 * 不同上传模式对初始化、分片上传、完成上传的处理方式不同：
 * <ul>
 *   <li>代理模式（proxy）：分片由服务端流式转发到 S3</li>
 *   <li>预签名模式（presign）：分片由客户端直传 S3，服务端仅负责元数据管理</li>
 * </ul>
 * </p>
 */
public interface UploadStrategy {

    /**
     * 获取当前策略支持的上传模式标识
     *
     * @return 上传模式，如 "proxy" 或 "presign"
     */
    String getMode();

    /**
     * 初始化上传
     * <p>公共流程：秒传检查 → ensureBucket → 生成 fileKey/objectKey → initiateMultipartUpload → INSERT file + chunk 记录</p>
     *
     * @param request 上传初始化请求
     * @return 上传初始化响应
     */
    UploadInitResponse init(UploadInitRequest request);

    /**
     * 上传分片
     * <p>代理模式：服务端流式转发分片到 S3，更新 chunk 记录</p>
     * <p>预签名模式：由客户端直传 S3，此方法抛出 UnsupportedOperationException</p>
     *
     * @param uploadId   S3 Upload ID
     * @param partNumber 分片序号
     * @param file       分片文件内容
     * @return 分片上传响应
     */
    ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file);

    /**
     * 完成上传
     * <p>公共流程：幂等检查 → 校验分片 → 乐观锁 → S3 合并 → 回滚 → 回调</p>
     *
     * @param uploadId S3 Upload ID
     * @return 文件唯一标识 fileKey
     */
    String complete(String uploadId);
}
