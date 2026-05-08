package com.storage.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;
import java.util.List;

@Data
public class PresignRefreshRequest {

    @NotBlank
    @Schema(description = "S3 分片上传 ID", example = "xxxx-yyyy-zzzz", requiredMode = Schema.RequiredMode.REQUIRED)
    private String uploadId;

    @Schema(description = "需要刷新的分片序号列表，为空则刷新所有未上传分片", example = "[1, 3, 5]")
    private List<Integer> partNumbers;
}
