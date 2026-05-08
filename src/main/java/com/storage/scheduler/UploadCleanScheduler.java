package com.storage.scheduler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.S3ObjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 过期上传清理定时任务
 * <p>
 * 每小时执行一次，清理超时未完成的上传任务：
 * <ol>
 *   <li>查询 status=0 且 created_at 超过 expire_hours 的 file 记录</li>
 *   <li>调用 S3 AbortMultipartUpload 清理未完成的分片</li>
 *   <li>删除关联的 chunk 记录</li>
 *   <li>删除 file 记录</li>
 * </ol>
 * </p>
 * <p>
 * 所有 S3 操作通过 S3ObjectService 接口调用，不直接依赖 AmazonS3 SDK。
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UploadCleanScheduler {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final S3ObjectService s3ObjectService;

    @Value("${file.upload.expire-hours:24}")
    private int expireHours;

    /**
     * 清理过期上传任务
     * <p>每小时执行一次，清理超过 expire_hours 仍未完成的上传任务。</p>
     */
    @Scheduled(fixedRate = 3600000)
    public void cleanExpiredUploads() {
        LocalDateTime threshold = LocalDateTime.now().minusHours(expireHours);

        /* 查询所有超时的上传中文件 */
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getStatus, 0)
                .lt(FileEntity::getCreatedAt, threshold);
        List<FileEntity> expiredFiles = fileMapper.selectList(wrapper);

        int cleaned = 0;
        for (FileEntity file : expiredFiles) {
            try {
                /* 中止 S3 分片上传，释放已上传的分片资源 */
                if (file.getUploadId() != null) {
                    s3ObjectService.abortMultipartUpload(file.getBucket(), file.getObjectKey(), file.getUploadId());
                }
                /* 删除关联的 chunk 记录 */
                chunkMapper.delete(new LambdaQueryWrapper<ChunkEntity>()
                        .eq(ChunkEntity::getFileId, file.getId()));
                /* 删除 file 记录 */
                fileMapper.deleteById(file.getId());
                cleaned++;
            } catch (Exception e) {
                log.error("清理过期上传失败, fileKey={}, error={}", file.getFileKey(), e.getMessage());
            }
        }

        log.info("清理过期上传完成, 数量={}", cleaned);
    }
}
