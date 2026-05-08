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
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 上传策略模板方法基类
 * <p>
 * 封装代理模式和预签名模式的公共上传流程，子类只需实现差异部分。
 * 使用模板方法模式（Template Method）将不变流程固化在基类中，
 * 将可变逻辑延迟到子类实现，避免代码重复。
 * </p>
 *
 * <h3>公共初始化流程（init）：</h3>
 * <ol>
 *   <li>秒传检查：fileMd5 + bucket + path + status=1 联合查询</li>
 *   <li>确保 Bucket 存在</li>
 *   <li>生成 fileKey 和 objectKey</li>
 *   <li>调用 S3 initiateMultipartUpload 获取 Upload ID</li>
 *   <li>创建 file 记录（status=0 上传中）和 chunk 记录</li>
 * </ol>
 *
 * <h3>公共完成流程（complete）：</h3>
 * <ol>
 *   <li>幂等检查：若 status=1 直接返回 fileKey</li>
 *   <li>校验所有分片已上传（chunk status=1）</li>
 *   <li>乐观锁：UPDATE file SET status=1 WHERE id=? AND status=0</li>
 *   <li>S3 合并：CompleteMultipartUpload</li>
 *   <li>失败回滚：若 S3 合并失败，恢复 status=0</li>
 *   <li>异步回调：通知调用方上传完成</li>
 * </ol>
 */
@Slf4j
public abstract class AbstractUploadStrategy implements UploadStrategy {

    protected final FileMapper fileMapper;
    protected final ChunkMapper chunkMapper;
    protected final S3ObjectService s3ObjectService;
    protected final S3Config s3Config;
    protected final CallbackService callbackService;
    protected final FileService fileService;

    protected AbstractUploadStrategy(FileMapper fileMapper,
                                     ChunkMapper chunkMapper,
                                     S3ObjectService s3ObjectService,
                                     S3Config s3Config,
                                     CallbackService callbackService,
                                     FileService fileService) {
        this.fileMapper = fileMapper;
        this.chunkMapper = chunkMapper;
        this.s3ObjectService = s3ObjectService;
        this.s3Config = s3Config;
        this.callbackService = callbackService;
        this.fileService = fileService;
    }

    /**
     * 初始化上传 — 公共流程
     * <p>
     * 流程：秒传检查 → ensureBucket → 生成 fileKey/objectKey → initiateMultipartUpload → 创建 file + chunk 记录
     * 子类可通过覆写 {@link #afterInit} 扩展初始化后的差异化逻辑（如预签名模式生成预签名 URL）。
     * </p>
     */
    @Override
    public UploadInitResponse init(UploadInitRequest request) {
        /* 1. 秒传检查：同一 bucket 同一目录下相同 MD5 且已完成的文件视为重复 */
        FileEntity existing = fileService.findCompletedFile(request.getFileMd5(), request.getBucket(), request.getPath());
        if (existing != null) {
            log.info("秒传命中, fileMd5={}, bucket={}, path={}, fileKey={}",
                    request.getFileMd5(), request.getBucket(), request.getPath(), existing.getFileKey());
            return new UploadInitResponse(null, existing.getFileKey(), 0, 0, null);
        }

        /* 2. 确保 Bucket 存在，不存在则自动创建 */
        fileService.ensureBucketExists(request.getBucket());

        /* 3. 生成文件唯一标识和 S3 对象键 */
        String fileKey = UUID.randomUUID().toString();
        String ext = fileService.getExtension(request.getFileName());
        String objectKey = StringUtils.hasText(request.getPath())
                ? request.getPath() + "/" + fileKey + ext
                : fileKey + ext;

        /* 4. 调用 S3 初始化分片上传，获取 Upload ID */
        String uploadId = s3ObjectService.initiateMultipartUpload(request.getBucket(), objectKey);

        /* 5. 计算分片数量，默认 5MB */
        long chunkSize = request.getChunkSize() != null ? request.getChunkSize() : 5 * 1024 * 1024L;
        int chunkCount = (int) Math.ceil((double) request.getFileSize() / chunkSize);

        /* 6. 创建 file 记录，状态=上传中 */
        FileEntity fileEntity = new FileEntity();
        fileEntity.setFileKey(fileKey);
        fileEntity.setFileName(request.getFileName());
        fileEntity.setFileMd5(request.getFileMd5());
        fileEntity.setFileSize(request.getFileSize());
        fileEntity.setContentType(request.getContentType());
        fileEntity.setBucket(request.getBucket());
        fileEntity.setPath(request.getPath());
        fileEntity.setObjectKey(objectKey);
        fileEntity.setStatus(0);
        fileEntity.setUploadId(uploadId);
        fileEntity.setCallbackUrl(request.getCallbackUrl());
        fileEntity.setCreatedAt(LocalDateTime.now());
        fileEntity.setUpdatedAt(LocalDateTime.now());
        fileMapper.insert(fileEntity);

        /* 7. 批量创建 chunk 记录，状态=待上传 */
        List<ChunkEntity> chunks = new ArrayList<>();
        for (int i = 1; i <= chunkCount; i++) {
            ChunkEntity chunk = new ChunkEntity();
            chunk.setUploadId(uploadId);
            chunk.setFileId(fileEntity.getId());
            chunk.setPartNumber(i);
            chunk.setStatus(0);
            chunk.setCreatedAt(LocalDateTime.now());
            chunk.setUpdatedAt(LocalDateTime.now());
            chunks.add(chunk);
        }
        chunks.forEach(chunkMapper::insert);

        /* 8. 子类扩展点：预签名模式在此生成预签名 URL */
        UploadInitResponse response = new UploadInitResponse(uploadId, fileKey, chunkCount, chunkSize, null);
        afterInit(request, fileEntity, response);

        return response;
    }

    /**
     * 初始化后的扩展点，子类可覆写以添加差异化逻辑
     * <p>默认空实现，预签名模式可在此生成预签名 URL 并设置到 response 中。</p>
     *
     * @param request   上传初始化请求
     * @param fileEntity 已创建的文件实体
     * @param response   上传初始化响应（可修改）
     */
    protected void afterInit(UploadInitRequest request, FileEntity fileEntity, UploadInitResponse response) {
        /* 默认空实现，子类按需覆写 */
    }

    /**
     * 完成上传 — 公共流程
     * <p>
     * 流程：幂等检查 → 校验分片 → 乐观锁 → S3 合并 → 失败回滚 → 异步回调
     * </p>
     * <p>
     * 并发安全：使用乐观锁（UPDATE file SET status=1 WHERE id=? AND status=0）保证
     * 只有一个线程能成功执行 S3 合并，避免重复合并。
     * </p>
     */
    @Override
    public String complete(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);

        /* 1. 幂等检查：若文件已完成，直接返回 fileKey（处理调用方重试场景） */
        if (fileEntity.getStatus() == 1) {
            log.info("上传已完成（幂等返回）, uploadId={}, fileKey={}", uploadId, fileEntity.getFileKey());
            return fileEntity.getFileKey();
        }

        /* 2. 校验所有分片已上传（chunk status=1） */
        List<ChunkEntity> chunks = chunkMapper.selectList(
                new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId()));
        for (ChunkEntity chunk : chunks) {
            if (chunk.getStatus() != 1) {
                throw new BusinessException(ErrorCode.PARTS_NOT_COMPLETE);
            }
        }

        /* 3. 乐观锁：尝试将 file 状态从 0 更新为 1，只有一行受影响才表示当前线程获得执行权 */
        int affected = chunkMapper.updateStatusToCompleted(fileEntity.getId());
        if (affected == 0) {
            /* 其他线程已完成合并，直接返回 fileKey（幂等） */
            log.info("乐观锁竞争失败，文件已被其他线程完成, uploadId={}", uploadId);
            return fileEntity.getFileKey();
        }

        /* 4. S3 合并分片 */
        try {
            List<com.amazonaws.services.s3.model.PartETag> partETags = chunks.stream()
                    .map(c -> new com.amazonaws.services.s3.model.PartETag(c.getPartNumber(), c.getEtag()))
                    .collect(Collectors.toList());
            s3ObjectService.completeMultipartUpload(
                    fileEntity.getBucket(), fileEntity.getObjectKey(), uploadId, partETags);
        } catch (Exception e) {
            /* 5. S3 合并失败，回滚 file 状态为上传中，允许重试 */
            log.error("S3 合并失败，回滚 file 状态, uploadId={}", uploadId, e);
            chunkMapper.updateStatusToUploading(fileEntity.getId());
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        /* 6. 异步回调通知 */
        new Thread(() -> callbackService.notifyCallback(fileEntity)).start();

        return fileEntity.getFileKey();
    }

    /**
     * 根据 Upload ID 查找文件实体
     *
     * @param uploadId S3 Upload ID
     * @return 文件实体
     * @throws BusinessException 上传任务不存在时抛出
     */
    protected FileEntity findByUploadId(String uploadId) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getUploadId, uploadId);
        FileEntity file = fileMapper.selectOne(wrapper);
        if (file == null) {
            throw new BusinessException(ErrorCode.UPLOAD_NOT_FOUND);
        }
        return file;
    }
}
