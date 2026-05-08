package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class FileDetailResponse {

    @Schema(description = "文件唯一标识")
    private String fileKey;

    @Schema(description = "原始文件名")
    private String fileName;

    @Schema(description = "文件大小（字节）")
    private Long fileSize;

    @Schema(description = "文件 MD5 哈希值")
    private String fileMd5;

    @Schema(description = "MIME 类型")
    private String contentType;

    @Schema(description = "S3 存储桶名称")
    private String bucket;

    @Schema(description = "文件目录路径")
    private String path;

    @Schema(description = "文件状态：0-上传中 1-已完成")
    private Integer status;

    @Schema(description = "创建时间")
    private String createdAt;

    @Schema(description = "更新时间")
    private String updatedAt;
}
