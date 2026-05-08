package com.storage.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class UploadInitRequest {

    @NotBlank
    @Schema(description = "原始文件名", example = "large-video.mp4", requiredMode = Schema.RequiredMode.REQUIRED)
    private String fileName;

    @NotNull
    @Schema(description = "文件大小（字节）", example = "1073741824", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long fileSize;

    @NotBlank
    @Schema(description = "文件 MD5 哈希值", example = "5d41402abc4b2a76b9719d911017c592", requiredMode = Schema.RequiredMode.REQUIRED)
    private String fileMd5;

    @Schema(description = "MIME 类型", example = "video/mp4")
    private String contentType;

    @NotBlank
    @Schema(description = "S3 存储桶名称", example = "my-bucket", requiredMode = Schema.RequiredMode.REQUIRED)
    private String bucket;

    @Schema(description = "文件目录路径", example = "videos/2024")
    private String path;

    @Schema(description = "分片大小（字节），默认 5MB", example = "5242880")
    private Long chunkSize;

    @NotBlank
    @Schema(description = "上传模式：proxy（代理）/ presign（预签名直传）", example = "proxy", requiredMode = Schema.RequiredMode.REQUIRED)
    private String uploadMode;

    @Schema(description = "上传完成回调 URL（可选）", example = "https://example.com/callback")
    private String callbackUrl;
}
