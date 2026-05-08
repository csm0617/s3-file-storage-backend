package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UploadInitResponse {

    @Schema(description = "S3 分片上传 ID")
    private String uploadId;

    @Schema(description = "文件唯一标识")
    private String fileKey;

    @Schema(description = "总分片数")
    private int chunkCount;

    @Schema(description = "分片大小（字节）")
    private long chunkSize;

    @Schema(description = "预签名上传 URL 列表（仅 presign 模式）")
    private List<PresignedUrlItem> presignedUrls;
}
