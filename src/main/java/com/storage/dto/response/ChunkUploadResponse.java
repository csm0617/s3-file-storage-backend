package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChunkUploadResponse {

    @Schema(description = "分片序号")
    private int partNumber;

    @Schema(description = "S3 返回的 ETag")
    private String etag;
}
