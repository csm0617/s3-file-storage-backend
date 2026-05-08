package com.storage.service;

import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.dto.response.UploadInitResponse;
import com.storage.dto.response.UploadProgressResponse;
import com.storage.entity.FileEntity;
import org.springframework.web.multipart.MultipartFile;

/**
 * 上传服务接口
 * <p>
 * 提供分片上传的初始化、分片上传、完成上传、进度查询、取消上传等功能。
 * 初始化和完成上传委托给策略模式，根据上传模式选择对应策略执行。
 * </p>
 */
public interface UploadService {

    /** 初始化上传（委托给策略） */
    UploadInitResponse init(UploadInitRequest request);

    /** 上传分片（仅代理模式使用） */
    ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file);

    /** 完成上传（委托给策略） */
    String complete(String uploadId);

    /** 查询上传进度（断点续传） */
    UploadProgressResponse progress(String uploadId);

    /** 取消上传 */
    void cancel(String uploadId);

    /** 根据 Upload ID 查找文件实体 */
    FileEntity findByUploadId(String uploadId);
}
