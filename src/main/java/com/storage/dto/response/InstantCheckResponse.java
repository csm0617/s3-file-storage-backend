package com.storage.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class InstantCheckResponse {

    @Schema(description = "是否秒传命中")
    private boolean instant;

    @Schema(description = "已有文件的唯一标识（秒传命中时返回）")
    private String fileKey;

    public static InstantCheckResponse hit(String fileKey) {
        return new InstantCheckResponse(true, fileKey);
    }

    public static InstantCheckResponse miss() {
        return new InstantCheckResponse(false, null);
    }
}
