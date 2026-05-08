package com.storage.service.upload;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.dto.response.UploadInitResponse;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.CallbackService;
import com.storage.service.FileService;
import com.storage.service.S3ObjectService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;

/**
 * 代理模式上传策略
 * <p>
 * 代理模式下，调用方将分片数据发送到文件服务，文件服务流式转发到 S3。
 * 适用于调用方无法直连 S3 的场景（如内网调用方、需要服务端校验的场景）。
 * </p>
 *
 * <h3>与预签名模式的区别：</h3>
 * <ul>
 *   <li>分片上传：代理模式由服务端转发分片到 S3；预签名模式由客户端直传 S3</li>
 *   <li>初始化：代理模式不生成预签名 URL；预签名模式为每个分片生成预签名 URL</li>
 * </ul>
 */
@Slf4j
@Service
public class ProxyUploadStrategy extends AbstractUploadStrategy {

    public ProxyUploadStrategy(FileMapper fileMapper,
                               ChunkMapper chunkMapper,
                               S3ObjectService s3ObjectService,
                               S3Config s3Config,
                               CallbackService callbackService,
                               FileService fileService) {
        super(fileMapper, chunkMapper, s3ObjectService, s3Config, callbackService, fileService);
    }

    /**
     * 返回代理模式标识
     */
    @Override
    public String getMode() {
        return "proxy";
    }

    /**
     * 代理模式初始化上传
     * <p>直接调用父类公共流程，不生成预签名 URL。</p>
     */
    @Override
    public UploadInitResponse init(UploadInitRequest request) {
        return super.init(request);
    }

    /**
     * 代理模式上传分片
     * <p>
     * 流程：
     * 1. 查找文件实体，若已完成则直接返回（幂等）
     * 2. 查找 chunk 记录，若已上传则返回已有 ETag（幂等）
     * 3. 流式转发分片数据到 S3 UploadPart
     * 4. 更新 chunk 记录的 ETag 和状态
     * </p>
     *
     * @param uploadId   S3 Upload ID
     * @param partNumber 分片序号
     * @param file       分片文件内容
     * @return 分片上传响应（包含 partNumber 和 ETag）
     */
    @Override
    public ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file) {
        FileEntity fileEntity = findByUploadId(uploadId);

        /* 幂等：若文件已完成，直接返回 */
        if (fileEntity.getStatus() == 1) {
            return new ChunkUploadResponse(partNumber, null);
        }

        /* 查找 chunk 记录 */
        LambdaQueryWrapper<ChunkEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChunkEntity::getFileId, fileEntity.getId());
        wrapper.eq(ChunkEntity::getPartNumber, partNumber);
        ChunkEntity chunk = chunkMapper.selectOne(wrapper);
        if (chunk == null) {
            throw new BusinessException(ErrorCode.INVALID_PART_NUMBER);
        }

        /* 幂等：若分片已上传，直接返回已有 ETag */
        if (chunk.getStatus() == 1) {
            return new ChunkUploadResponse(partNumber, chunk.getEtag());
        }

        /* 流式转发分片数据到 S3 */
        try {
            String etag = s3ObjectService.uploadPart(
                    fileEntity.getBucket(), fileEntity.getObjectKey(),
                    uploadId, partNumber, file.getInputStream(), file.getSize());

            /* 更新 chunk 记录 */
            chunk.setEtag(etag);
            chunk.setChunkSize(file.getSize());
            chunk.setStatus(1);
            chunk.setUpdatedAt(LocalDateTime.now());
            chunkMapper.updateById(chunk);

            return new ChunkUploadResponse(partNumber, etag);
        } catch (Exception e) {
            log.error("代理模式分片上传失败, uploadId={}, partNumber={}", uploadId, partNumber, e);
            throw new BusinessException(ErrorCode.S3_ERROR);
        }
    }

    /**
     * 代理模式完成上传
     * <p>直接调用父类公共流程。</p>
     */
    @Override
    public String complete(String uploadId) {
        return super.complete(uploadId);
    }
}
