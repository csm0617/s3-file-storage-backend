package com.storage.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class PartCompleteRequest {

    @NotBlank
    @Schema(description = "S3 分片上传 ID", example = "xxxx-yyyy-zzzz", requiredMode = Schema.RequiredMode.REQUIRED)
    private String uploadId;

    @NotNull
    @Schema(description = "分片序号（从 1 开始）", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer partNumber;

    @NotBlank
    @Schema(description = "S3 返回的 ETag", example = "\"abc123def456\"", requiredMode = Schema.RequiredMode.REQUIRED)
    private String etag;

    @Schema(description = "分片 MD5（可选，用于完整性校验）", example = "d41d8cd98f00b204e9800998ecf8427e")
    private String chunkMd5;
}
