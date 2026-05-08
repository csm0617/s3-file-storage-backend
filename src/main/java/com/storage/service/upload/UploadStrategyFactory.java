package com.storage.service.upload;

import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 上传策略工厂
 * <p>
 * 根据 uploadMode（proxy / presign）查找对应的上传策略实现。
 * 利用 Spring 的自动注入机制，将所有 UploadStrategy 实现类收集到列表中，
 * 通过 getMode() 方法匹配对应的策略。
 * </p>
 *
 * <h3>使用方式：</h3>
 * <pre>
 *   UploadStrategy strategy = factory.getStrategy("proxy");
 *   UploadInitResponse response = strategy.init(request);
 * </pre>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UploadStrategyFactory {

    private final List<UploadStrategy> strategies;

    /**
     * 根据上传模式获取对应的策略实现
     *
     * @param mode 上传模式，如 "proxy" 或 "presign"
     * @return 对应的上传策略
     * @throws BusinessException 不支持的上传模式时抛出
     */
    public UploadStrategy getStrategy(String mode) {
        return strategies.stream()
                .filter(s -> s.getMode().equalsIgnoreCase(mode))
                .findFirst()
                .orElseThrow(() -> {
                    log.warn("不支持的上传模式: {}", mode);
                    return new BusinessException(ErrorCode.S3_ERROR.getCode(), "不支持的上传模式: " + mode);
                });
    }
}
