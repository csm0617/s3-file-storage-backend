package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PresignedUrlItem {

    @Schema(description = "分片序号")
    private int partNumber;

    @Schema(description = "预签名上传 URL")
    private String uploadUrl;
}
