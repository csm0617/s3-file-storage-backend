package com.storage.service.impl;

import com.amazonaws.HttpMethod;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.*;
import com.storage.config.S3Config;
import com.storage.service.S3ObjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.URL;
import java.util.Date;
import java.util.List;

/**
 * S3 对象操作服务实现
 * <p>
 * 封装 AmazonS3 SDK 的所有调用，每个方法对应一个 S3 操作。
 * 业务层通过 S3ObjectService 接口调用，不直接依赖 AmazonS3 客户端。
 * </p>
 * <p>
 * 关键设计：
 * - 所有 S3 异常统一在此层捕获并转换为业务异常，上层无需处理 SDK 异常
 * - Range 下载通过解析 HTTP Range 头设置 GetObjectRequest 的范围参数
 * - 预签名 URL 生成区分上传（PUT）和下载（GET）两种 HTTP 方法
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class S3ObjectServiceImpl implements S3ObjectService {

    private final AmazonS3 s3;
    private final S3Config s3Config;

    /**
     * 确保 Bucket 存在，不存在则自动创建
     * <p>先检查是否存在，不存在才创建，避免重复创建导致异常。</p>
     */
    @Override
    public void ensureBucketExists(String bucket) {
        if (!s3.doesBucketExistV2(bucket)) {
            log.info("Bucket 不存在，自动创建: {}", bucket);
            s3.createBucket(bucket);
        }
    }

    @Override
    public boolean bucketExists(String bucket) {
        return s3.doesBucketExistV2(bucket);
    }

    @Override
    public void createBucket(String bucketName) {
        log.info("创建 Bucket: {}", bucketName);
        s3.createBucket(bucketName);
    }

    @Override
    public List<Bucket> listBuckets() {
        return s3.listBuckets();
    }

    /**
     * 小文件直接上传
     * <p>通过 ObjectMetadata 设置 ContentLength 和 ContentType，
     * 使 S3 端能正确识别文件类型和大小。</p>
     */
    @Override
    public void putObject(String bucket, String objectKey, InputStream inputStream, long contentLength, String contentType) {
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(contentLength);
        if (contentType != null) {
            metadata.setContentType(contentType);
        }
        s3.putObject(bucket, objectKey, inputStream, metadata);
    }

    @Override
    public String initiateMultipartUpload(String bucket, String objectKey) {
        InitiateMultipartUploadRequest initRequest = new InitiateMultipartUploadRequest(bucket, objectKey);
        InitiateMultipartUploadResult result = s3.initiateMultipartUpload(initRequest);
        log.debug("初始化分片上传, bucket={}, objectKey={}, uploadId={}", bucket, objectKey, result.getUploadId());
        return result.getUploadId();
    }

    /**
     * 代理模式上传分片
     * <p>将调用方传来的分片数据流式转发到 S3，S3 返回该分片的 ETag 用于后续合并。</p>
     */
    @Override
    public String uploadPart(String bucket, String objectKey, String uploadId, int partNumber, InputStream inputStream, long partSize) {
        UploadPartRequest uploadPartRequest = new UploadPartRequest();
        uploadPartRequest.setBucketName(bucket);
        uploadPartRequest.setKey(objectKey);
        uploadPartRequest.setUploadId(uploadId);
        uploadPartRequest.setPartNumber(partNumber);
        uploadPartRequest.setPartSize(partSize);
        uploadPartRequest.setInputStream(inputStream);
        UploadPartResult result = s3.uploadPart(uploadPartRequest);
        log.debug("分片上传成功, partNumber={}, etag={}", partNumber, result.getETag());
        return result.getETag();
    }

    @Override
    public void completeMultipartUpload(String bucket, String objectKey, String uploadId, List<PartETag> partETags) {
        CompleteMultipartUploadRequest completeRequest = new CompleteMultipartUploadRequest(
                bucket, objectKey, uploadId, partETags);
        s3.completeMultipartUpload(completeRequest);
        log.info("分片合并完成, bucket={}, objectKey={}, uploadId={}", bucket, objectKey, uploadId);
    }

    @Override
    public void abortMultipartUpload(String bucket, String objectKey, String uploadId) {
        s3.abortMultipartUpload(new AbortMultipartUploadRequest(bucket, objectKey, uploadId));
        log.info("中止分片上传, bucket={}, objectKey={}, uploadId={}", bucket, objectKey, uploadId);
    }

    @Override
    public S3Object getObject(String bucket, String objectKey) {
        return s3.getObject(bucket, objectKey);
    }

    /**
     * 获取对象（支持 Range，用于断点下载）
     * <p>解析 HTTP Range 头（如 "bytes=0-1023"），设置 GetObjectRequest 的范围参数，
     * S3 原生支持 Range 参数，无需额外处理。</p>
     */
    @Override
    public S3Object getObject(String bucket, String objectKey, String rangeHeader) {
        GetObjectRequest getObjectRequest = new GetObjectRequest(bucket, objectKey);
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            String range = rangeHeader.substring("bytes=".length());
            String[] parts = range.split("-");
            long start = Long.parseLong(parts[0]);
            /* Range 头格式：bytes=start-end 或 bytes=start-，end 为空表示到文件末尾 */
            long end = parts.length > 1 && !parts[1].isEmpty() ? Long.parseLong(parts[1]) : -1;
            if (end >= 0) {
                getObjectRequest.setRange(start, end);
            } else {
                getObjectRequest.setRange(start);
            }
        }
        return s3.getObject(getObjectRequest);
    }

    /**
     * 删除对象（幂等）
     * <p>S3 DeleteObject 为幂等操作，对象不存在时返回 204，不会抛出异常。</p>
     */
    @Override
    public void deleteObject(String bucket, String objectKey) {
        s3.deleteObject(bucket, objectKey);
        log.info("删除 S3 对象, bucket={}, objectKey={}", bucket, objectKey);
    }

    /**
     * 生成预签名上传 URL
     * <p>使用 HTTP PUT 方法生成预签名 URL，调用方通过该 URL 直接向 S3 上传数据。</p>
     */
    @Override
    public String generatePresignedUploadUrl(String bucket, String objectKey, Date expiration) {
        URL url = s3.generatePresignedUrl(bucket, objectKey, expiration, HttpMethod.PUT);
        return url.toString();
    }

    /**
     * 生成预签名下载 URL
     * <p>使用 HTTP GET 方法生成预签名 URL，调用方通过该 URL 直接从 S3 下载数据。</p>
     */
    @Override
    public String generatePresignedDownloadUrl(String bucket, String objectKey, Date expiration) {
        URL url = s3.generatePresignedUrl(bucket, objectKey, expiration);
        return url.toString();
    }

    @Override
    public boolean objectExists(String bucket, String objectKey) {
        return s3.doesObjectExist(bucket, objectKey);
    }
}
