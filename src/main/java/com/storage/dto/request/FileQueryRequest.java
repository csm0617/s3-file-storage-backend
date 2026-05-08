package com.storage.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Data
public class FileQueryRequest {

    @Schema(description = "页码（从 1 开始）", example = "1")
    private Integer page = 1;

    @Schema(description = "每页条数", example = "20")
    private Integer size = 20;

    @Schema(description = "按存储桶筛选", example = "my-bucket")
    private String bucket;

    @Schema(description = "按目录路径筛选（前缀匹配）", example = "docs")
    private String path;

    @Schema(description = "按 MIME 类型筛选", example = "image/png")
    private String contentType;

    @Schema(description = "按状态筛选：0-上传中 1-已完成", example = "1")
    private Integer status;
}
