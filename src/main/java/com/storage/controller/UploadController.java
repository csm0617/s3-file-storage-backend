package com.storage.controller;

import com.storage.common.Result;
import com.storage.dto.request.PartCompleteRequest;
import com.storage.dto.request.PresignRefreshRequest;
import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.dto.response.PresignedUrlItem;
import com.storage.dto.response.UploadInitResponse;
import com.storage.dto.response.UploadProgressResponse;
import com.storage.entity.FileEntity;
import com.storage.service.PresignService;
import com.storage.service.UploadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.validation.Valid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 分片上传 Controller
 * <p>
 * 提供分片上传的初始化、分片上传、完成上传、预签名模式相关接口。
 * 代理模式和预签名模式的差异通过策略模式在 Service 层处理，
 * Controller 层仅负责请求转发和响应封装。
 * </p>
 */
@RestController
@RequestMapping("/api/v1/upload")
@Tag(name = "分片上传")
@RequiredArgsConstructor
public class UploadController {

    private final UploadService uploadService;
    private final PresignService presignService;

    /**
     * 初始化分片上传
     * <p>
     * 策略模式根据 uploadMode 选择对应策略：
     * - proxy：不生成预签名 URL
     * - presign：在策略内部生成预签名 URL 并设置到响应中
     * </p>
     */
    @PostMapping("/init")
    @Operation(summary = "初始化分片上传", description = "初始化分片上传，uploadMode=proxy 为代理模式，uploadMode=presign 为预签名直传模式")
    public Result<UploadInitResponse> init(@Valid @RequestBody UploadInitRequest request) {
        UploadInitResponse response = uploadService.init(request);
        return Result.success(response);
    }

    /**
     * 上传分片（代理模式）
     * <p>调用方将分片数据发送到文件服务，文件服务流式转发到 S3。</p>
     */
    @PostMapping("/chunk")
    @Operation(summary = "上传分片", description = "代理模式上传分片，文件服务流式转发到 S3")
    public Result<ChunkUploadResponse> uploadChunk(@Parameter(description = "S3 分片上传 ID") @RequestParam("uploadId") String uploadId,
                                                    @Parameter(description = "分片序号（从 1 开始）") @RequestParam("partNumber") int partNumber,
                                                    @Parameter(description = "分片文件") @RequestParam("file") MultipartFile file) {
        return Result.success(uploadService.uploadChunk(uploadId, partNumber, file));
    }

    /**
     * 完成分片上传（代理模式）
     * <p>幂等接口，若文件已完成直接返回 fileKey。</p>
     */
    @PostMapping("/complete")
    @Operation(summary = "完成分片上传", description = "代理模式完成上传，幂等接口")
    public Result<Map<String, Object>> complete(@Parameter(description = "S3 分片上传 ID") @RequestParam("uploadId") String uploadId) {
        String fileKey = uploadService.complete(uploadId);
        Map<String, Object> data = new HashMap<>();
        data.put("fileKey", fileKey);
        return Result.success(data);
    }

    /**
     * 预签名分片完成通知
     * <p>
     * 调用方直传 S3 成功后，通知文件服务该分片已上传。
     * 若所有分片已上传完成，自动触发 S3 合并。
     * </p>
     */
    @PostMapping("/presign/part-complete")
    @Operation(summary = "预签名分片完成通知", description = "预签名模式分片上传完成通知，所有分片完成时自动触发合并")
    public Result<Map<String, Object>> partComplete(@io.swagger.v3.oas.annotations.parameters.RequestBody(description = "预签名分片完成通知请求") @Valid @org.springframework.web.bind.annotation.RequestBody PartCompleteRequest request) {
        boolean autoCompleted = presignService.partComplete(request);
        Map<String, Object> data = new HashMap<>();
        data.put("autoCompleted", autoCompleted);
        if (autoCompleted) {
            FileEntity fileEntity = uploadService.findByUploadId(request.getUploadId());
            data.put("fileKey", fileEntity.getFileKey());
        }
        return Result.success(data);
    }

    /**
     * 预签名完成上传（兜底接口）
     * <p>当 part-complete 未触发自动完成时，调用方可通过此接口显式触发完成。</p>
     */
    @PostMapping("/presign/complete")
    @Operation(summary = "预签名完成上传", description = "预签名模式完成上传（兜底），当 part-complete 未触发自动完成时使用")
    public Result<Map<String, Object>> presignComplete(@Parameter(description = "S3 分片上传 ID") @RequestParam("uploadId") String uploadId) {
        String fileKey = presignService.presignComplete(uploadId);
        Map<String, Object> data = new HashMap<>();
        data.put("fileKey", fileKey);
        return Result.success(data);
    }

    /**
     * 刷新预签名 URL
     * <p>当预签名 URL 过期时（MinIO 返回 403），调用方通过此接口获取新的预签名 URL。</p>
     */
    @PostMapping("/presign/refresh")
    @Operation(summary = "刷新预签名 URL", description = "刷新过期的预签名 URL（MinIO 返回 403 时使用）")
    public Result<Map<String, Object>> refreshUrls(@Valid @RequestBody PresignRefreshRequest request) {
        List<PresignedUrlItem> presignedUrls = presignService.refreshUrls(request);
        Map<String, Object> data = new HashMap<>();
        data.put("presignedUrls", presignedUrls);
        return Result.success(data);
    }

    /**
     * 查询上传进度（断点续传）
     * <p>两种上传模式统一查询 chunk 表中 status=1 的分片序号。</p>
     */
    @GetMapping("/progress")
    @Operation(summary = "查询上传进度", description = "查询上传进度，用于断点续传")
    public Result<UploadProgressResponse> progress(@Parameter(description = "S3 分片上传 ID") @RequestParam("uploadId") String uploadId) {
        return Result.success(uploadService.progress(uploadId));
    }

    /**
     * 取消上传
     * <p>中止 S3 分片上传，删除 chunk 和 file 记录。</p>
     */
    @DeleteMapping("/cancel")
    @Operation(summary = "取消上传", description = "取消上传，中止 S3 分片上传并清理记录")
    public Result<Void> cancel(@Parameter(description = "S3 分片上传 ID") @RequestParam("uploadId") String uploadId) {
        uploadService.cancel(uploadId);
        return Result.success();
    }
}
