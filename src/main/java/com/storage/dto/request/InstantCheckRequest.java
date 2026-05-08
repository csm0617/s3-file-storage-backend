package com.storage.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;

@Data
public class InstantCheckRequest {

    @NotBlank
    @Schema(description = "文件 MD5 哈希值", example = "d41d8cd98f00b204e9800998ecf8427e", requiredMode = Schema.RequiredMode.REQUIRED)
    private String fileMd5;

    @NotBlank
    @Schema(description = "原始文件名", example = "example.pdf", requiredMode = Schema.RequiredMode.REQUIRED)
    private String fileName;

    @Schema(description = "文件大小（字节）", example = "1048576")
    private Long fileSize;

    @NotBlank
    @Schema(description = "S3 存储桶名称", example = "my-bucket", requiredMode = Schema.RequiredMode.REQUIRED)
    private String bucket;

    @Schema(description = "文件目录路径", example = "docs/reports")
    private String path;
}
