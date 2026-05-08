package com.storage.service;

import com.amazonaws.services.s3.model.Bucket;
import com.amazonaws.services.s3.model.PartETag;
import com.amazonaws.services.s3.model.S3Object;

import java.io.InputStream;
import java.util.Date;
import java.util.List;

/**
 * S3 对象操作服务接口
 * <p>
 * 封装所有与 AmazonS3 SDK 的直接交互，业务层通过此接口访问 S3 存储，
 * 实现业务逻辑与底层存储 SDK 的解耦。便于后续替换存储实现（如切换到其他 S3 兼容存储）
 * 或在操作前后添加统一的日志、监控、限流等横切逻辑。
 * </p>
 */
public interface S3ObjectService {

    /**
     * 确保 Bucket 存在，不存在则自动创建
     * <p>用于上传文件前的自动 Bucket 初始化，保证上传流程不会因 Bucket 不存在而中断。</p>
     *
     * @param bucket 桶名
     */
    void ensureBucketExists(String bucket);

    /**
     * 检查 Bucket 是否存在
     *
     * @param bucket 桶名
     * @return true-存在，false-不存在
     */
    boolean bucketExists(String bucket);

    /**
     * 创建 Bucket
     *
     * @param bucketName 桶名
     */
    void createBucket(String bucketName);

    /**
     * 列出所有 Bucket
     *
     * @return Bucket 列表
     */
    List<Bucket> listBuckets();

    /**
     * 小文件直接上传
     * <p>适用于小于 5MB 的文件，通过单次 PutObject 请求完成上传。</p>
     *
     * @param bucket       桶名
     * @param objectKey    对象键
     * @param inputStream  文件输入流
     * @param contentLength 文件大小（字节）
     * @param contentType  MIME 类型
     */
    void putObject(String bucket, String objectKey, InputStream inputStream, long contentLength, String contentType);

    /**
     * 初始化分片上传，返回 Upload ID
     * <p>调用 S3 CreateMultipartUpload 接口，开启一个分片上传会话。</p>
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @return S3 分配的 Upload ID
     */
    String initiateMultipartUpload(String bucket, String objectKey);

    /**
     * 代理模式上传分片，返回 ETag
     * <p>由服务端流式转发分片数据到 S3，适用于代理上传模式。</p>
     *
     * @param bucket     桶名
     * @param objectKey  对象键
     * @param uploadId   分片上传 ID
     * @param partNumber 分片序号（从 1 开始）
     * @param inputStream 分片数据输入流
     * @param partSize   分片大小（字节）
     * @return S3 返回的分片 ETag
     */
    String uploadPart(String bucket, String objectKey, String uploadId, int partNumber, InputStream inputStream, long partSize);

    /**
     * 完成分片合并
     * <p>将所有已上传的分片在 S3 端合并为完整对象。</p>
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @param uploadId  分片上传 ID
     * @param partETags 所有分片的 PartNumber + ETag 列表
     */
    void completeMultipartUpload(String bucket, String objectKey, String uploadId, List<PartETag> partETags);

    /**
     * 中止分片上传
     * <p>取消未完成的分片上传，释放 S3 端已上传的分片资源。</p>
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @param uploadId  分片上传 ID
     */
    void abortMultipartUpload(String bucket, String objectKey, String uploadId);

    /**
     * 获取对象（用于下载），返回 S3Object
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @return S3Object 包含对象内容和元数据
     */
    S3Object getObject(String bucket, String objectKey);

    /**
     * 获取对象（支持 Range，用于断点下载）
     * <p>将 HTTP Range 头透传给 S3 GetObject 接口，实现断点续传下载。</p>
     *
     * @param bucket     桶名
     * @param objectKey  对象键
     * @param rangeHeader HTTP Range 请求头，如 "bytes=0-1023"
     * @return S3Object 包含指定范围的对象内容和元数据
     */
    S3Object getObject(String bucket, String objectKey, String rangeHeader);

    /**
     * 删除对象（幂等，对象不存在也返回成功）
     * <p>S3 DeleteObject 为幂等操作，即使对象不存在也返回 204，不会报错。</p>
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     */
    void deleteObject(String bucket, String objectKey);

    /**
     * 生成预签名上传 URL
     * <p>用于预签名模式，调用方获取 URL 后直接向 S3 上传分片数据。</p>
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @param expiration URL 过期时间
     * @return 预签名上传 URL 字符串
     */
    String generatePresignedUploadUrl(String bucket, String objectKey, Date expiration);

    /**
     * 生成预签名下载 URL
     * <p>用于生成临时下载链接，调用方可直接通过该 URL 下载文件。</p>
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @param expiration URL 过期时间
     * @return 预签名下载 URL 字符串
     */
    String generatePresignedDownloadUrl(String bucket, String objectKey, Date expiration);

    /**
     * 检查对象是否存在
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @return true-存在，false-不存在
     */
    boolean objectExists(String bucket, String objectKey);
}
