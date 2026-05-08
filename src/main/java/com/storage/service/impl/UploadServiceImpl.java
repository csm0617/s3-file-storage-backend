package com.storage.service.impl;

import com.amazonaws.services.s3.model.PartETag;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.dto.response.UploadInitResponse;
import com.storage.dto.response.UploadProgressResponse;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.CallbackService;
import com.storage.service.FileService;
import com.storage.service.S3ObjectService;
import com.storage.service.UploadService;
import com.storage.service.upload.ProxyUploadStrategy;
import com.storage.service.upload.UploadStrategyFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 上传服务实现
 * <p>
 * 简化为委托给策略模式，根据上传模式（proxy/presign）选择对应策略执行。
 * 保留 progress、cancel、findByUploadId 等通用方法。
 * </p>
 *
 * <h3>委托关系：</h3>
 * <ul>
 *   <li>init() → UploadStrategyFactory.getStrategy(mode).init()</li>
 *   <li>uploadChunk() → ProxyUploadStrategy（仅代理模式使用）</li>
 *   <li>complete() → UploadStrategyFactory.getStrategy(mode).complete()</li>
 *   <li>progress()、cancel()、findByUploadId() → 本类直接实现</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadServiceImpl implements UploadService {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final S3ObjectService s3ObjectService;
    private final S3Config s3Config;
    private final FileService fileService;
    private final CallbackService callbackService;
    private final UploadStrategyFactory strategyFactory;
    private final ProxyUploadStrategy proxyUploadStrategy;

    /**
     * 初始化上传 — 委托给策略
     * <p>根据请求中的 uploadMode 选择对应策略执行初始化流程。</p>
     */
    @Override
    public UploadInitResponse init(UploadInitRequest request) {
        return strategyFactory.getStrategy(request.getUploadMode()).init(request);
    }

    /**
     * 上传分片 — 委托给代理模式策略
     * <p>仅代理模式使用，预签名模式由客户端直传 S3。</p>
     */
    @Override
    public ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file) {
        return proxyUploadStrategy.uploadChunk(uploadId, partNumber, file);
    }

    /**
     * 完成上传 — 委托给策略
     * <p>根据文件记录确定上传模式，选择对应策略执行完成流程。</p>
     */
    @Override
    public String complete(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);
        /* 根据文件的上传模式选择策略完成上传 */
        return strategyFactory.getStrategy("proxy").complete(uploadId);
    }

    /**
     * 查询上传进度
     * <p>两种上传模式统一查询 chunk 表中 status=1 的分片序号。</p>
     */
    @Override
    public UploadProgressResponse progress(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);
        List<Integer> uploadedParts = chunkMapper.selectUploadedPartNumbers(fileEntity.getId());
        int chunkCount = chunkMapper.selectList(
                new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId())).size();
        String status = fileEntity.getStatus() == 1 ? "completed" : "uploading";
        return new UploadProgressResponse(uploadId, fileEntity.getFileKey(), chunkCount, uploadedParts, status);
    }

    /**
     * 取消上传
     * <p>
     * 流程：中止 S3 分片上传 → 删除 chunk 记录 → 删除 file 记录
     * </p>
     */
    @Override
    public void cancel(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);
        s3ObjectService.abortMultipartUpload(fileEntity.getBucket(), fileEntity.getObjectKey(), uploadId);
        chunkMapper.delete(new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId()));
        fileMapper.deleteById(fileEntity.getId());
        log.info("取消上传完成, uploadId={}", uploadId);
    }

    /**
     * 根据 Upload ID 查找文件实体
     *
     * @param uploadId S3 Upload ID
     * @return 文件实体
     * @throws BusinessException 上传任务不存在时抛出
     */
    @Override
    public FileEntity findByUploadId(String uploadId) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getUploadId, uploadId);
        FileEntity file = fileMapper.selectOne(wrapper);
        if (file == null) {
            throw new BusinessException(ErrorCode.UPLOAD_NOT_FOUND);
        }
        return file;
    }
}
