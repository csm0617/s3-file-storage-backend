package com.storage.service.impl;

import com.storage.entity.FileEntity;
import com.storage.service.CallbackService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

/**
 * 回调通知服务实现
 * <p>
 * 上传完成后，若 file 记录中 callback_url 非空，异步发送 HTTP POST 请求通知调用方。
 * 请求体包含 fileKey、fileName、fileSize、bucket、path、status。
 * 失败时重试最多 3 次（指数退避：1s、2s、4s）。
 * </p>
 */
@Slf4j
@Service
public class CallbackServiceImpl implements CallbackService {

    private final RestTemplate restTemplate;

    public CallbackServiceImpl(RestTemplateBuilder restTemplateBuilder) {
        this.restTemplate = restTemplateBuilder.build();
    }

    /**
     * 发送上传完成回调通知
     * <p>
     * 异步调用，失败时指数退避重试最多 3 次。
     * 回调结果记录日志（成功/失败）。
     * </p>
     *
     * @param file 已完成的文件实体
     */
    @Override
    public void notifyCallback(FileEntity file) {
        if (file.getCallbackUrl() == null || file.getCallbackUrl().isEmpty()) {
            return;
        }

        /* 构建回调请求体 */
        Map<String, Object> body = new HashMap<>();
        body.put("fileKey", file.getFileKey());
        body.put("fileName", file.getFileName());
        body.put("fileSize", file.getFileSize());
        body.put("bucket", file.getBucket());
        body.put("path", file.getPath());
        body.put("status", file.getStatus());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

        /* 指数退避重试，最多 3 次 */
        int maxRetries = 3;
        for (int i = 0; i < maxRetries; i++) {
            try {
                restTemplate.postForEntity(file.getCallbackUrl(), request, String.class);
                log.info("回调成功, fileKey={}, callbackUrl={}", file.getFileKey(), file.getCallbackUrl());
                return;
            } catch (Exception e) {
                long delay = (long) Math.pow(2, i) * 1000;
                log.warn("回调失败, 第{}次重试, fileKey={}, error={}", i + 1, file.getFileKey(), e.getMessage());
                if (i < maxRetries - 1) {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }
        log.error("回调最终失败, fileKey={}, callbackUrl={}", file.getFileKey(), file.getCallbackUrl());
    }
}
