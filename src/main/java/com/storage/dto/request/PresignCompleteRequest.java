package com.storage.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import javax.validation.constraints.NotBlank;

@Data
public class PresignCompleteRequest {

    @NotBlank
    @Schema(description = "S3 分片上传 ID", example = "xxxx-yyyy-zzzz", requiredMode = Schema.RequiredMode.REQUIRED)
    private String uploadId;
}
