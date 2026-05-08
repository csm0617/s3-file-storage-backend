package com.storage.service;

import com.storage.dto.request.FileQueryRequest;
import com.storage.dto.request.InstantCheckRequest;
import com.storage.dto.response.FileDetailResponse;
import com.storage.dto.response.FileDownloadUrlResponse;
import com.storage.dto.response.InstantCheckResponse;
import com.storage.entity.FileEntity;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * 文件服务接口
 * <p>
 * 提供小文件上传、下载、删除、秒传检查、文件列表查询、目录浏览等功能。
 * 所有 S3 操作通过 S3ObjectService 接口调用，不直接依赖 AmazonS3 SDK。
 * </p>
 */
public interface FileService {

    /** 秒传检查 */
    InstantCheckResponse instantCheck(InstantCheckRequest request);

    /** 小文件直接上传 */
    Map<String, Object> upload(MultipartFile file, String bucket, String path, String fileMd5, String callbackUrl);

    /** 文件下载（代理流式下载，支持 Range 断点下载，中文文件名） */
    ResponseEntity<Resource> download(String fileKey, String range);

    /** 获取预签名下载 URL */
    FileDownloadUrlResponse getDownloadUrl(String fileKey);

    /** 删除文件（status=0 拒绝，S3 删除幂等） */
    void delete(String fileKey);

    /** 文件列表查询（分页） */
    Map<String, Object> list(FileQueryRequest request);

    /** 查询文件详情 */
    FileDetailResponse detail(String fileKey);

    /** 目录浏览 */
    Map<String, Object> directories(String bucket, String path);

    /** 校验文件已完成（status=1），上传中的文件拒绝操作 */
    FileEntity getAndValidateCompleted(String fileKey);

    /** 查找已完成的文件（秒传查询条件：fileMd5 + bucket + path + status=1） */
    FileEntity findCompletedFile(String fileMd5, String bucket, String path);

    /** 根据 fileKey 查找文件实体 */
    FileEntity findByFileKey(String fileKey);

    /** 确保 Bucket 存在，不存在则自动创建 */
    void ensureBucketExists(String bucket);

    /** 获取文件扩展名（含点号） */
    String getExtension(String fileName);
}
