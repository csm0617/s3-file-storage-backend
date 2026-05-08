package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UploadProgressResponse {

    @Schema(description = "S3 分片上传 ID")
    private String uploadId;

    @Schema(description = "文件唯一标识")
    private String fileKey;

    @Schema(description = "总分片数")
    private int chunkCount;

    @Schema(description = "已上传的分片序号列表")
    private List<Integer> uploadedParts;

    @Schema(description = "上传状态：uploading-上传中 completed-已完成")
    private String status;
}
