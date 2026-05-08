package com.storage.service.upload;

import com.storage.config.S3Config;
import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.dto.response.PresignedUrlItem;
import com.storage.dto.response.UploadInitResponse;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.CallbackService;
import com.storage.service.FileService;
import com.storage.service.S3ObjectService;
import com.amazonaws.services.s3.model.PartETag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 预签名模式上传策略
 * <p>
 * 预签名模式下，文件服务生成预签名 URL，调用方直接将分片数据上传到 S3，
 * 文件服务不参与分片数据传输，仅负责元数据管理和合并触发。
 * 适用于调用方可直连 S3 的场景，减少文件服务的带宽和负载压力。
 * </p>
 *
 * <h3>与代理模式的区别：</h3>
 * <ul>
 *   <li>分片上传：预签名模式由客户端直传 S3，服务端不转发数据</li>
 *   <li>初始化：预签名模式为每个分片生成预签名上传 URL</li>
 *   <li>分片完成通知：客户端上传成功后通过 part-complete 接口通知服务端</li>
 * </ul>
 */
@Slf4j
@Service
public class PresignUploadStrategy extends AbstractUploadStrategy {

    public PresignUploadStrategy(FileMapper fileMapper,
                                 ChunkMapper chunkMapper,
                                 S3ObjectService s3ObjectService,
                                 S3Config s3Config,
                                 CallbackService callbackService,
                                 FileService fileService) {
        super(fileMapper, chunkMapper, s3ObjectService, s3Config, callbackService, fileService);
    }

    /**
     * 返回预签名模式标识
     */
    @Override
    public String getMode() {
        return "presign";
    }

    /**
     * 预签名模式初始化上传
     * <p>在公共流程基础上，为每个分片生成预签名上传 URL。</p>
     */
    @Override
    public UploadInitResponse init(UploadInitRequest request) {
        return super.init(request);
    }

    /**
     * 初始化后的扩展：为所有分片生成预签名上传 URL
     * <p>
     * 预签名模式的差异化逻辑：初始化完成后，为每个 chunk 生成一个预签名上传 URL，
     * 调用方通过这些 URL 直接向 S3 上传分片数据，无需经过文件服务中转。
     * </p>
     *
     * @param request   上传初始化请求
     * @param fileEntity 已创建的文件实体
     * @param response   上传初始化响应（设置 presignedUrls）
     */
    @Override
    protected void afterInit(UploadInitRequest request, FileEntity fileEntity, UploadInitResponse response) {
        long expiration = s3Config.getPresign().getUploadExpiration();
        Date expireDate = new Date(System.currentTimeMillis() + expiration);

        /* 查询该文件的所有 chunk 记录，为每个分片生成预签名 URL */
        List<PresignedUrlItem> presignedUrls = response.getPresignedUrls() != null
                ? response.getPresignedUrls()
                : new java.util.ArrayList<>();

        /* 为所有分片生成预签名 URL */
        for (int i = 1; i <= response.getChunkCount(); i++) {
            String url = s3ObjectService.generatePresignedUploadUrl(
                    fileEntity.getBucket(), fileEntity.getObjectKey(), expireDate);
            presignedUrls.add(new PresignedUrlItem(i, url));
        }
        response.setPresignedUrls(presignedUrls);

        log.info("预签名模式初始化完成, 已生成 {} 个预签名 URL, uploadId={}",
                presignedUrls.size(), response.getUploadId());
    }

    /**
     * 预签名模式不支持服务端分片上传
     * <p>预签名模式下分片由客户端直传 S3，服务端不参与数据传输。
     * 客户端上传成功后通过 part-complete 接口通知服务端更新元数据。</p>
     *
     * @throws UnsupportedOperationException 始终抛出，预签名模式不支持此操作
     */
    @Override
    public ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file) {
        throw new UnsupportedOperationException("预签名模式不支持服务端分片上传，请使用 part-complete 接口通知分片完成");
    }

    /**
     * 预签名模式完成上传
     * <p>直接调用父类公共流程。</p>
     */
    @Override
    public String complete(String uploadId) {
        return super.complete(uploadId);
    }
}
