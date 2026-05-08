package com.storage.service;

import com.storage.dto.request.PartCompleteRequest;
import com.storage.dto.request.PresignRefreshRequest;
import com.storage.dto.response.PresignedUrlItem;

import java.util.List;

/**
 * 预签名模式服务接口
 * <p>
 * 处理预签名模式下的分片完成通知、兜底完成和 URL 刷新逻辑。
 * 预签名模式下，客户端直传 S3，服务端仅负责元数据管理和合并触发。
 * </p>
 */
public interface PresignService {

    /**
     * 预签名分片完成通知
     *
     * @param request 分片完成请求
     * @return true-自动完成触发，false-未触发自动完成
     */
    boolean partComplete(PartCompleteRequest request);

    /**
     * 预签名兜底完成接口
     *
     * @param uploadId S3 Upload ID
     * @return 文件唯一标识 fileKey
     */
    String presignComplete(String uploadId);

    /**
     * 刷新预签名 URL
     *
     * @param request 刷新请求
     * @return 新的预签名 URL 列表
     */
    List<PresignedUrlItem> refreshUrls(PresignRefreshRequest request);
}
