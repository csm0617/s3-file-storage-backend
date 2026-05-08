package com.storage.config;

import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * S3 客户端配置
 * <p>
 * 配置 MinIO/S3 连接参数，包括 endpoint、accessKey、secretKey、region 等。
 * 所有敏感配置使用 ${ENV_VAR:default} 格式，支持环境变量覆盖。
 * </p>
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "s3")
public class S3Config {

    /** S3 端点地址 */
    private String endpoint;

    /** 访问密钥 */
    private String accessKey;

    /** 秘密密钥 */
    private String secretKey;

    /** 区域，默认 us-east-1 */
    private String region = "us-east-1";

    /** 是否启用路径风格访问（MinIO 需要设为 true） */
    private boolean pathStyleAccess = true;

    /** 预签名 URL 配置 */
    private Presign presign = new Presign();

    /**
     * 预签名 URL 过期时间配置
     */
    @Data
    public static class Presign {
        /** 上传预签名 URL 过期时间（毫秒），默认 1 小时 */
        private long uploadExpiration = 3600000L;
        /** 下载预签名 URL 过期时间（毫秒），默认 1 小时 */
        private long downloadExpiration = 3600000L;
    }

    /**
     * 创建 AmazonS3 客户端 Bean
     * <p>配置路径风格访问以兼容 MinIO。</p>
     */
    @Bean
    public AmazonS3 amazonS3() {
        BasicAWSCredentials credentials = new BasicAWSCredentials(accessKey, secretKey);
        AwsClientBuilder.EndpointConfiguration endpointConfig =
                new AwsClientBuilder.EndpointConfiguration(endpoint, region);
        return AmazonS3ClientBuilder.standard()
                .withCredentials(new AWSStaticCredentialsProvider(credentials))
                .withEndpointConfiguration(endpointConfig)
                .withPathStyleAccessEnabled(pathStyleAccess)
                .build();
    }
}
