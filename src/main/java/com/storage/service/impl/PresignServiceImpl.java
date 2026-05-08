package com.storage.service.impl;

import com.amazonaws.services.s3.model.PartETag;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.PartCompleteRequest;
import com.storage.dto.request.PresignRefreshRequest;
import com.storage.dto.response.PresignedUrlItem;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.CallbackService;
import com.storage.service.PresignService;
import com.storage.service.S3ObjectService;
import com.storage.service.UploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 预签名模式服务实现
 * <p>
 * 处理预签名模式下的分片完成通知、兜底完成和 URL 刷新逻辑。
 * 预签名模式下，客户端直传 S3，服务端仅负责元数据管理和合并触发。
 * </p>
 *
 * <h3>核心流程：</h3>
 * <ul>
 *   <li>partComplete：客户端上传分片成功后通知服务端 → 更新 chunk → 自动完成检测 → 乐观锁 → S3 合并 → 回滚</li>
 *   <li>presignComplete：兜底完成接口，当 partComplete 未触发自动完成时由调用方显式调用</li>
 *   <li>refreshUrls：为未上传的分片刷新预签名 URL</li>
 * </ul>
 *
 * <h3>并发安全：</h3>
 * <p>
 * partComplete 中的自动完成检测使用乐观锁（UPDATE file SET status=1 WHERE id=? AND status=0），
 * 保证只有一个线程能成功执行 S3 合并。若 S3 合并失败，回滚 file 状态为上传中，允许重试。
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PresignServiceImpl implements PresignService {

    private final ChunkMapper chunkMapper;
    private final FileMapper fileMapper;
    private final S3ObjectService s3ObjectService;
    private final S3Config s3Config;
    private final UploadService uploadService;
    private final CallbackService callbackService;

    /**
     * 预签名分片完成通知
     * <p>
     * 调用方直传 S3 成功后，通知文件服务该分片已上传。
     * 更新 chunk 记录后自动检测是否所有分片已上传完成，
     * 若全部完成则自动触发 S3 合并。
     * </p>
     *
     * <h3>流程：</h3>
     * <ol>
     *   <li>若文件已完成，直接返回 true（幂等）</li>
     *   <li>更新 chunk 记录的 etag、chunkMd5（可选）和 status=1</li>
     *   <li>自动完成检测：对比已上传分片数与总分片数</li>
     *   <li>乐观锁：UPDATE file SET status=1 WHERE id=? AND status=0</li>
     *   <li>S3 合并：CompleteMultipartUpload</li>
     *   <li>失败回滚：恢复 file 状态为上传中</li>
     * </ol>
     *
     * @param request 分片完成请求（uploadId, partNumber, etag, chunkMd5 可选）
     * @return true-自动完成触发，false-未触发自动完成
     */
    @Override
    public boolean partComplete(PartCompleteRequest request) {
        FileEntity fileEntity = uploadService.findByUploadId(request.getUploadId());

        /* 幂等：若文件已完成，直接返回 true */
        if (fileEntity.getStatus() == 1) {
            log.info("分片完成通知：文件已完成（幂等）, uploadId={}, partNumber={}", request.getUploadId(), request.getPartNumber());
            return true;
        }

        /* 查找 chunk 记录 */
        LambdaQueryWrapper<ChunkEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChunkEntity::getFileId, fileEntity.getId());
        wrapper.eq(ChunkEntity::getPartNumber, request.getPartNumber());
        ChunkEntity chunk = chunkMapper.selectOne(wrapper);
        if (chunk == null) {
            throw new BusinessException(ErrorCode.INVALID_PART_NUMBER);
        }

        /* 更新 chunk 记录：etag 必填，chunkMd5 可选（用于完整性校验） */
        if (chunk.getStatus() != 1) {
            chunk.setEtag(request.getEtag());
            chunk.setChunkMd5(request.getChunkMd5());
            chunk.setStatus(1);
            chunk.setUpdatedAt(LocalDateTime.now());
            chunkMapper.updateById(chunk);
        }

        /* 自动完成检测：对比已上传分片数与总分片数 */
        int uploadedCount = chunkMapper.countUploadedParts(fileEntity.getId());
        int totalCount = chunkMapper.selectList(
                new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId())).size();

        if (uploadedCount == totalCount) {
            /* 乐观锁：尝试将 file 状态从 0 更新为 1 */
            int affected = chunkMapper.updateStatusToCompleted(fileEntity.getId());
            if (affected > 0) {
                try {
                    /* S3 合并分片 */
                    List<ChunkEntity> allChunks = chunkMapper.selectList(
                            new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId()));
                    List<PartETag> partETags = allChunks.stream()
                            .map(c -> new PartETag(c.getPartNumber(), c.getEtag()))
                            .collect(Collectors.toList());
                    s3ObjectService.completeMultipartUpload(
                            fileEntity.getBucket(), fileEntity.getObjectKey(), request.getUploadId(), partETags);

                    /* 异步回调通知 */
                    new Thread(() -> callbackService.notifyCallback(fileEntity)).start();
                    log.info("预签名自动完成触发, uploadId={}, fileKey={}", request.getUploadId(), fileEntity.getFileKey());
                    return true;
                } catch (Exception e) {
                    /* S3 合并失败，回滚 file 状态为上传中，允许重试 */
                    log.error("预签名自动完成 S3 合并失败，回滚状态, uploadId={}", request.getUploadId(), e);
                    chunkMapper.updateStatusToUploading(fileEntity.getId());
                    throw new BusinessException(ErrorCode.S3_ERROR);
                }
            }
        }

        return false;
    }

    /**
     * 预签名兜底完成接口
     * <p>
     * 当 part-complete 未触发自动完成时（如网络异常导致未收到自动完成响应），
     * 调用方可通过此接口显式触发完成。
     * </p>
     *
     * <h3>流程：</h3>
     * <ol>
     *   <li>若文件已完成，直接返回 fileKey（幂等兜底）</li>
     *   <li>校验所有分片已上传</li>
     *   <li>乐观锁 + S3 合并 + 失败回滚</li>
     * </ol>
     *
     * @param uploadId S3 Upload ID
     * @return 文件唯一标识 fileKey
     */
    @Override
    public String presignComplete(String uploadId) {
        FileEntity fileEntity = uploadService.findByUploadId(uploadId);

        /* 幂等：若文件已完成，直接返回 fileKey */
        if (fileEntity.getStatus() == 1) {
            log.info("预签名完成：文件已完成（幂等）, uploadId={}", uploadId);
            return fileEntity.getFileKey();
        }

        /* 校验所有分片已上传 */
        List<ChunkEntity> chunks = chunkMapper.selectList(
                new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId()));
        for (ChunkEntity chunk : chunks) {
            if (chunk.getStatus() != 1) {
                throw new BusinessException(ErrorCode.PARTS_NOT_COMPLETE);
            }
        }

        /* 乐观锁：尝试将 file 状态从 0 更新为 1 */
        int affected = chunkMapper.updateStatusToCompleted(fileEntity.getId());
        if (affected == 0) {
            /* 其他线程已完成合并，直接返回 fileKey（幂等） */
            log.info("预签名完成：乐观锁竞争失败，文件已被其他线程完成, uploadId={}", uploadId);
            return fileEntity.getFileKey();
        }

        try {
            /* S3 合并分片 */
            List<PartETag> partETags = chunks.stream()
                    .map(c -> new PartETag(c.getPartNumber(), c.getEtag()))
                    .collect(Collectors.toList());
            s3ObjectService.completeMultipartUpload(
                    fileEntity.getBucket(), fileEntity.getObjectKey(), uploadId, partETags);

            /* 异步回调通知 */
            new Thread(() -> callbackService.notifyCallback(fileEntity)).start();
        } catch (Exception e) {
            /* S3 合并失败，回滚 file 状态为上传中，允许重试 */
            log.error("预签名完成 S3 合并失败，回滚状态, uploadId={}", uploadId, e);
            chunkMapper.updateStatusToUploading(fileEntity.getId());
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        return fileEntity.getFileKey();
    }

    /**
     * 刷新预签名 URL
     * <p>
     * 当预签名 URL 过期时（MinIO 返回 403），调用方通过此接口获取新的预签名 URL。
     * 仅允许刷新未上传的分片（status=0），已上传的分片不生成新 URL。
     * </p>
     *
     * <h3>逻辑：</h3>
     * <ol>
     *   <li>检查文件状态，若 status=1（已完成）则返回错误码 10006</li>
     *   <li>查询未上传的分片（status=0），支持按 partNumbers 过滤</li>
     *   <li>为每个未上传分片生成新的预签名上传 URL</li>
     * </ol>
     *
     * @param request 刷新请求（uploadId, partNumbers 可选）
     * @return 新的预签名 URL 列表
     */
    @Override
    public List<PresignedUrlItem> refreshUrls(PresignRefreshRequest request) {
        FileEntity fileEntity = uploadService.findByUploadId(request.getUploadId());

        /* status=1 校验：上传已完成不允许刷新 URL */
        if (fileEntity.getStatus() == 1) {
            throw new BusinessException(ErrorCode.UPLOAD_EXPIRED_OR_COMPLETED);
        }

        /* 查询未上传的分片（status=0），支持按 partNumbers 过滤 */
        LambdaQueryWrapper<ChunkEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ChunkEntity::getFileId, fileEntity.getId());
        wrapper.eq(ChunkEntity::getStatus, 0);
        if (request.getPartNumbers() != null && !request.getPartNumbers().isEmpty()) {
            wrapper.in(ChunkEntity::getPartNumber, request.getPartNumbers());
        }
        List<ChunkEntity> pendingChunks = chunkMapper.selectList(wrapper);

        /* 生成新的预签名上传 URL */
        long expiration = s3Config.getPresign().getUploadExpiration();
        Date expireDate = new Date(System.currentTimeMillis() + expiration);

        return pendingChunks.stream().map(chunk -> {
            String url = s3ObjectService.generatePresignedUploadUrl(
                    fileEntity.getBucket(), fileEntity.getObjectKey(), expireDate);
            return new PresignedUrlItem(chunk.getPartNumber(), url);
        }).collect(Collectors.toList());
    }
}
