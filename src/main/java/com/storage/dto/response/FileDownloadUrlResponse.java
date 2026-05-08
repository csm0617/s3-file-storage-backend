package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class FileDownloadUrlResponse {

    @Schema(description = "预签名下载 URL")
    private String downloadUrl;

    @Schema(description = "URL 有效期（秒）")
    private long expiresIn;
}
