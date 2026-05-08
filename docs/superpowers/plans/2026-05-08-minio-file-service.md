# MinIO 文件服务实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 实现基于 MinIO 的文件存储服务，支持分片上传（代理+预签名）、断点续传、秒传、下载、删除、查询等完整能力。

**Architecture:** Spring Boot REST API 服务，MySQL 存储元数据，MinIO/S3 存储文件。代理模式下服务端流式转发分片到 S3；预签名模式下服务端生成预签名 URL，调用方直传 MinIO，通过 part-complete 通知服务端更新进度。自动完成检测 + 乐观锁保证并发安全。

**Tech Stack:** Java 8, Spring Boot 2.7.x, AWS SDK for Java 1.12.x, MyBatis Plus 3.5.x, Flyway, springdoc-openapi 1.7.x, Maven

---

## 文件结构

```
storage/
├── pom.xml
├── src/main/java/com/storage/
│   ├── StorageApplication.java
│   ├── config/
│   │   ├── S3Config.java
│   │   ├── SwaggerConfig.java
│   │   └── WebMvcConfig.java
│   ├── controller/
│   │   ├── FileController.java
│   │   ├── UploadController.java
│   │   └── BucketController.java
│   ├── service/
│   │   ├── FileService.java
│   │   ├── UploadService.java
│   │   ├── PresignService.java
│   │   ├── CallbackService.java
│   │   └── impl/
│   │       ├── FileServiceImpl.java
│   │       ├── UploadServiceImpl.java
│   │       ├── PresignServiceImpl.java
│   │       └── CallbackServiceImpl.java
│   ├── mapper/
│   │   ├── FileMapper.java
│   │   └── ChunkMapper.java
│   ├── entity/
│   │   ├── FileEntity.java
│   │   └── ChunkEntity.java
│   ├── dto/
│   │   ├── request/
│   │   │   ├── InstantCheckRequest.java
│   │   │   ├── UploadInitRequest.java
│   │   │   ├── PartCompleteRequest.java
│   │   │   ├── PresignRefreshRequest.java
│   │   │   ├── PresignCompleteRequest.java
│   │   │   └── FileQueryRequest.java
│   │   └── response/
│   │       ├── InstantCheckResponse.java
│   │       ├── UploadInitResponse.java
│   │       ├── UploadProgressResponse.java
│   │       ├── ChunkUploadResponse.java
│   │       ├── PresignedUrlItem.java
│   │       ├── FileDownloadUrlResponse.java
│   │       └── FileDetailResponse.java
│   ├── common/
│   │   ├── Result.java
│   │   ├── ErrorCode.java
│   │   └── BusinessException.java
│   ├── interceptor/
│   │   └── LoggingInterceptor.java
│   ├── exception/
│   │   └── GlobalExceptionHandler.java
│   └── scheduler/
│       └── UploadCleanScheduler.java
├── src/main/resources/
│   ├── application.yml
│   ├── application-dev.yml
│   ├── db/migration/
│   │   ├── V1__create_file_table.sql
│   │   └── V2__create_chunk_table.sql
│   └── mapper/
│       ├── FileMapper.xml
│       └── ChunkMapper.xml
└── docs/
    └── usage-guide.md
```

---

### Task 1: 项目脚手架

**Files:**
- Create: `pom.xml`
- Create: `src/main/java/com/storage/StorageApplication.java`
- Create: `src/main/resources/application.yml`
- Create: `src/main/resources/application-dev.yml`

- [ ] **Step 1: 创建 pom.xml**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>2.7.18</version>
    </parent>

    <groupId>com.storage</groupId>
    <artifactId>file-storage-service</artifactId>
    <version>1.0.0</version>

    <properties>
        <java.version>1.8</java.version>
        <aws-sdk.version>1.12.767</aws-sdk.version>
        <mybatis-plus.version>3.5.9</mybatis-plus.version>
        <springdoc.version>1.7.0</springdoc.version>
    </properties>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-flyway</artifactId>
        </dependency>
        <dependency>
            <groupId>mysql</groupId>
            <artifactId>mysql-connector-java</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>com.baomidou</groupId>
            <artifactId>mybatis-plus-boot-starter</artifactId>
            <version>${mybatis-plus.version}</version>
        </dependency>
        <dependency>
            <groupId>com.amazonaws</groupId>
            <artifactId>aws-java-sdk-s3</artifactId>
            <version>${aws-sdk.version}</version>
        </dependency>
        <dependency>
            <groupId>org.springdoc</groupId>
            <artifactId>springdoc-openapi-ui</artifactId>
            <version>${springdoc.version}</version>
        </dependency>
        <dependency>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <optional>true</optional>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
                <configuration>
                    <excludes>
                        <exclude>
                            <groupId>org.projectlombok</groupId>
                            <artifactId>lombok</artifactId>
                        </exclude>
                    </excludes>
                </configuration>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 2: 创建启动类**

```java
package com.storage;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class StorageApplication {
    public static void main(String[] args) {
        SpringApplication.run(StorageApplication.class, args);
    }
}
```

- [ ] **Step 3: 创建 application.yml**

```yaml
server:
  port: 8080
  servlet:
    context-path: /

spring:
  datasource:
    url: ${MYSQL_URL:jdbc:mysql://172.16.209.11:3306/file_storage?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai}
    username: ${MYSQL_USERNAME:root}
    password: ${MYSQL_PASSWORD:123456}
    driver-class-name: com.mysql.cj.jdbc.Driver
  servlet:
    multipart:
      max-file-size: 100MB
      max-request-size: 100MB

mybatis-plus:
  mapper-locations: classpath*:/mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
    log-impl: org.apache.ibatis.logging.slf4j.Slf4jImpl
  global-config:
    db-config:
      id-type: auto

springdoc:
  api-docs:
    path: /v3/api-docs
  swagger-ui:
    path: /swagger-ui.html

s3:
  endpoint: ${S3_ENDPOINT:http://172.16.209.11:9000}
  access-key: ${S3_ACCESS_KEY:minioadmin}
  secret-key: ${S3_SECRET_KEY:minioadmin}
  region: ${S3_REGION:us-east-1}
  path-style-access: true
  presign:
    upload-expiration: ${S3_PRESIGN_UPLOAD_EXPIRATION:3600000}
    download-expiration: ${S3_PRESIGN_DOWNLOAD_EXPIRATION:3600000}

file:
  upload:
    default-chunk-size: ${FILE_DEFAULT_CHUNK_SIZE:5242880}
    max-file-size: ${FILE_MAX_FILE_SIZE:5368709120}
    expire-hours: ${FILE_UPLOAD_EXPIRE_HOURS:24}
  callback:
    enabled: ${FILE_CALLBACK_ENABLED:true}
    retry-times: ${FILE_CALLBACK_RETRY_TIMES:3}
```

- [ ] **Step 4: 创建 application-dev.yml**

```yaml
spring:
  flyway:
    enabled: true
    locations: classpath:db/migration
    baseline-on-migrate: true

logging:
  level:
    com.storage: DEBUG
```

- [ ] **Step 5: 验证项目能编译启动**

Run: `cd /Users/csm/Desktop/Project/storage && mvn compile -q`
Expected: BUILD SUCCESS

- [ ] **Step 6: Commit**

```bash
git init
git add -A
git commit -m "feat: 项目脚手架 - pom.xml, 启动类, 配置文件"
```

---

### Task 2: 数据库迁移脚本

**Files:**
- Create: `src/main/resources/db/migration/V1__create_file_table.sql`
- Create: `src/main/resources/db/migration/V2__create_chunk_table.sql`

- [ ] **Step 1: 创建 file 表迁移**

```sql
CREATE TABLE IF NOT EXISTS `file` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `file_key` VARCHAR(64) NOT NULL,
    `file_name` VARCHAR(255) NOT NULL,
    `file_md5` VARCHAR(32) NOT NULL,
    `file_size` BIGINT NOT NULL,
    `content_type` VARCHAR(128) NOT NULL DEFAULT 'application/octet-stream',
    `bucket` VARCHAR(64) NOT NULL,
    `path` VARCHAR(512) NOT NULL DEFAULT '',
    `object_key` VARCHAR(512) NOT NULL,
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0-上传中 1-已完成',
    `upload_id` VARCHAR(128) NOT NULL DEFAULT '',
    `callback_url` VARCHAR(512) NOT NULL DEFAULT '',
    `unique_key` VARCHAR(609) AS (IF(`status` = 1, CONCAT(`file_md5`, '/', `bucket`, '/', `path`), NULL)) STORED,
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_file_key` (`file_key`),
    UNIQUE KEY `uk_unique_key` (`unique_key`),
    KEY `idx_file_md5` (`file_md5`),
    KEY `idx_bucket_path` (`bucket`, `path`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- [ ] **Step 2: 创建 chunk 表迁移**

```sql
CREATE TABLE IF NOT EXISTS `chunk` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `upload_id` VARCHAR(128) NOT NULL,
    `file_id` BIGINT NOT NULL,
    `part_number` INT NOT NULL,
    `chunk_size` BIGINT NOT NULL DEFAULT 0,
    `chunk_md5` VARCHAR(32) NOT NULL DEFAULT '',
    `etag` VARCHAR(128) NOT NULL DEFAULT '',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '0-待上传 1-已上传 2-已合并',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY `uk_file_part` (`file_id`, `part_number`),
    KEY `idx_upload_id` (`upload_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "feat: Flyway 数据库迁移脚本 - file 表和 chunk 表"
```

---

### Task 3: 通用基础设施

**Files:**
- Create: `src/main/java/com/storage/common/Result.java`
- Create: `src/main/java/com/storage/common/ErrorCode.java`
- Create: `src/main/java/com/storage/common/BusinessException.java`
- Create: `src/main/java/com/storage/exception/GlobalExceptionHandler.java`

- [ ] **Step 1: 创建统一响应 Result**

```java
package com.storage.common;

import lombok.Data;

@Data
public class Result<T> {
    private int code;
    private String message;
    private T data;

    public static <T> Result<T> success(T data) {
        Result<T> r = new Result<>();
        r.setCode(0);
        r.setMessage("success");
        r.setData(data);
        return r;
    }

    public static <T> Result<T> success() {
        return success(null);
    }

    public static <T> Result<T> error(int code, String message) {
        Result<T> r = new Result<>();
        r.setCode(code);
        r.setMessage(message);
        return r;
    }

    public static <T> Result<T> error(ErrorCode errorCode) {
        return error(errorCode.getCode(), errorCode.getMessage());
    }
}
```

- [ ] **Step 2: 创建错误码枚举**

```java
package com.storage.common;

import lombok.Getter;

@Getter
public enum ErrorCode {
    SUCCESS(0, "成功"),
    FILE_NOT_FOUND(10001, "文件不存在"),
    FILE_ALREADY_EXISTS(10002, "文件已存在"),
    UPLOAD_NOT_FOUND(10003, "上传任务不存在"),
    INVALID_PART_NUMBER(10004, "分片序号不合法"),
    PARTS_NOT_COMPLETE(10005, "分片未全部上传完成"),
    UPLOAD_EXPIRED_OR_COMPLETED(10006, "上传已过期或已完成"),
    FILE_UPLOADING(10008, "文件上传中，不允许此操作"),
    S3_ERROR(20001, "S3 操作失败"),
    DB_ERROR(20002, "数据库操作失败"),
    CALLBACK_ERROR(20003, "回调通知失败");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
```

- [ ] **Step 3: 创建业务异常**

```java
package com.storage.common;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {
    private final int code;

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.code = errorCode.getCode();
    }
}
```

- [ ] **Step 4: 创建全局异常处理**

```java
package com.storage.exception;

import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.common.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<?> handleBusinessException(BusinessException e) {
        log.warn("业务异常: code={}, message={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<?> handleException(Exception e) {
        log.error("系统异常", e);
        return Result.error(ErrorCode.DB_ERROR);
    }
}
```

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: 通用基础设施 - Result, ErrorCode, BusinessException, GlobalExceptionHandler"
```

---

### Task 4: Entity + Mapper 层

**Files:**
- Create: `src/main/java/com/storage/entity/FileEntity.java`
- Create: `src/main/java/com/storage/entity/ChunkEntity.java`
- Create: `src/main/java/com/storage/mapper/FileMapper.java`
- Create: `src/main/java/com/storage/mapper/ChunkMapper.java`
- Create: `src/main/resources/mapper/FileMapper.xml`
- Create: `src/main/resources/mapper/ChunkMapper.xml`

- [ ] **Step 1: 创建 FileEntity**

```java
package com.storage.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("file")
public class FileEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String fileKey;
    private String fileName;
    private String fileMd5;
    private Long fileSize;
    private String contentType;
    private String bucket;
    private String path;
    private String objectKey;
    private Integer status;
    private String uploadId;
    private String callbackUrl;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
```

- [ ] **Step 2: 创建 ChunkEntity**

```java
package com.storage.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("chunk")
public class ChunkEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String uploadId;
    private Long fileId;
    private Integer partNumber;
    private Long chunkSize;
    private String chunkMd5;
    private String etag;
    private Integer status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
```

- [ ] **Step 3: 创建 FileMapper**

```java
package com.storage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.storage.entity.FileEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FileMapper extends BaseMapper<FileEntity> {
}
```

- [ ] **Step 4: 创建 ChunkMapper**

```java
package com.storage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.storage.entity.ChunkEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import java.util.List;

@Mapper
public interface ChunkMapper extends BaseMapper<ChunkEntity> {

    @Select("SELECT part_number FROM chunk WHERE file_id = #{fileId} AND status = 1 ORDER BY part_number")
    List<Integer> selectUploadedPartNumbers(@Param("fileId") Long fileId);

    @Select("SELECT COUNT(*) FROM chunk WHERE file_id = #{fileId} AND status = 1")
    int countUploadedParts(@Param("fileId") Long fileId);

    @Update("UPDATE file SET status = 1 WHERE id = #{id} AND status = 0")
    int updateStatusToCompleted(@Param("id") Long id);

    @Update("UPDATE file SET status = 0 WHERE id = #{id} AND status = 1")
    int updateStatusToUploading(@Param("id") Long id);
}
```

- [ ] **Step 5: 创建 Mapper XML 文件**

FileMapper.xml:
```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="com.storage.mapper.FileMapper">
</mapper>
```

ChunkMapper.xml:
```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
<mapper namespace="com.storage.mapper.ChunkMapper">
</mapper>
```

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "feat: Entity + Mapper 层 - FileEntity, ChunkEntity, FileMapper, ChunkMapper"
```

---

### Task 5: S3 配置

**Files:**
- Create: `src/main/java/com/storage/config/S3Config.java`

- [ ] **Step 1: 创建 S3 配置类**

```java
package com.storage.config;

import com.amazonaws.ClientConfiguration;
import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "s3")
public class S3Config {
    private String endpoint;
    private String accessKey;
    private String secretKey;
    private String region = "us-east-1";
    private boolean pathStyleAccess = true;
    private Presign presign = new Presign();

    @Data
    public static class Presign {
        private long uploadExpiration = 3600000;
        private long downloadExpiration = 3600000;
    }

    @Bean
    public AmazonS3 amazonS3() {
        BasicAWSCredentials credentials = new BasicAWSCredentials(accessKey, secretKey);
        ClientConfiguration clientConfig = new ClientConfiguration();
        clientConfig.setSignerOverride("AWSS3V4SignerType");

        AmazonS3ClientBuilder builder = AmazonS3ClientBuilder.standard()
                .withCredentials(new AWSStaticCredentialsProvider(credentials))
                .withEndpointConfiguration(new AwsClientBuilder.EndpointConfiguration(endpoint, region))
                .withClientConfiguration(clientConfig);

        if (pathStyleAccess) {
            builder.withPathStyleAccessEnabled(true);
        }

        return builder.build();
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add -A
git commit -m "feat: S3 配置 - AmazonS3 Bean, 预签名过期时间配置"
```

---

### Task 6: 日志拦截器

**Files:**
- Create: `src/main/java/com/storage/interceptor/LoggingInterceptor.java`
- Create: `src/main/java/com/storage/config/WebMvcConfig.java`

- [ ] **Step 1: 创建日志拦截器**

```java
package com.storage.interceptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ContentCachingResponseWrapper;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
public class LoggingInterceptor implements HandlerInterceptor {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String START_TIME = "requestStartTime";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START_TIME, System.currentTimeMillis());
        Map<String, Object> params = new HashMap<>();
        request.getParameterMap().forEach((k, v) -> params.put(k, v.length == 1 ? v[0] : v));
        log.info(">>> {} {}, params: {}", request.getMethod(), request.getRequestURI(), params);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        long start = (long) request.getAttribute(START_TIME);
        long cost = System.currentTimeMillis() - start;
        int status = response.getStatus();
        log.info("<<< {} {}, status: {}, cost: {}ms", request.getMethod(), request.getRequestURI(), status, cost);
    }
}
```

- [ ] **Step 2: 创建 WebMvcConfig 注册拦截器**

```java
package com.storage.config;

import com.storage.interceptor.LoggingInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final LoggingInterceptor loggingInterceptor;

    public WebMvcConfig(LoggingInterceptor loggingInterceptor) {
        this.loggingInterceptor = loggingInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(loggingInterceptor)
                .addPathPatterns("/api/**");
    }
}
```

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "feat: 日志拦截器 - 请求出入参 + 耗时记录"
```

---

### Task 7: Swagger 配置

**Files:**
- Create: `src/main/java/com/storage/config/SwaggerConfig.java`

- [ ] **Step 1: 创建 Swagger 配置**

```java
package com.storage.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwaggerConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("文件存储服务 API")
                        .description("基于 MinIO 的文件存储服务，支持分片上传、断点续传、秒传等能力")
                        .version("1.0.0"));
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add -A
git commit -m "feat: Swagger 配置 - OpenAPI 3.0 文档"
```

---

### Task 8: DTO 定义

**Files:**
- Create: `src/main/java/com/storage/dto/request/InstantCheckRequest.java`
- Create: `src/main/java/com/storage/dto/request/UploadInitRequest.java`
- Create: `src/main/java/com/storage/dto/request/PartCompleteRequest.java`
- Create: `src/main/java/com/storage/dto/request/PresignRefreshRequest.java`
- Create: `src/main/java/com/storage/dto/request/PresignCompleteRequest.java`
- Create: `src/main/java/com/storage/dto/request/FileQueryRequest.java`
- Create: `src/main/java/com/storage/dto/response/InstantCheckResponse.java`
- Create: `src/main/java/com/storage/dto/response/UploadInitResponse.java`
- Create: `src/main/java/com/storage/dto/response/UploadProgressResponse.java`
- Create: `src/main/java/com/storage/dto/response/ChunkUploadResponse.java`
- Create: `src/main/java/com/storage/dto/response/PresignedUrlItem.java`
- Create: `src/main/java/com/storage/dto/response/FileDownloadUrlResponse.java`
- Create: `src/main/java/com/storage/dto/response/FileDetailResponse.java`

- [ ] **Step 1: 创建请求 DTO**

InstantCheckRequest:
```java
package com.storage.dto.request;

import lombok.Data;
import javax.validation.constraints.NotBlank;

@Data
public class InstantCheckRequest {
    @NotBlank private String fileMd5;
    @NotBlank private String fileName;
    private Long fileSize;
    @NotBlank private String bucket;
    private String path;
}
```

UploadInitRequest:
```java
package com.storage.dto.request;

import lombok.Data;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class UploadInitRequest {
    @NotBlank private String fileName;
    @NotNull private Long fileSize;
    @NotBlank private String fileMd5;
    private String contentType;
    @NotBlank private String bucket;
    private String path;
    private Long chunkSize;
    @NotBlank private String uploadMode;
    private String callbackUrl;
}
```

PartCompleteRequest:
```java
package com.storage.dto.request;

import lombok.Data;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;

@Data
public class PartCompleteRequest {
    @NotBlank private String uploadId;
    @NotNull private Integer partNumber;
    @NotBlank private String etag;
    private String chunkMd5;
}
```

PresignRefreshRequest:
```java
package com.storage.dto.request;

import lombok.Data;
import javax.validation.constraints.NotBlank;
import java.util.List;

@Data
public class PresignRefreshRequest {
    @NotBlank private String uploadId;
    private List<Integer> partNumbers;
}
```

PresignCompleteRequest:
```java
package com.storage.dto.request;

import lombok.Data;
import javax.validation.constraints.NotBlank;

@Data
public class PresignCompleteRequest {
    @NotBlank private String uploadId;
}
```

FileQueryRequest:
```java
package com.storage.dto.request;

import lombok.Data;

@Data
public class FileQueryRequest {
    private Integer page = 1;
    private Integer size = 20;
    private String bucket;
    private String path;
    private String contentType;
    private Integer status;
}
```

- [ ] **Step 2: 创建响应 DTO**

InstantCheckResponse:
```java
package com.storage.dto.response;

import lombok.Data;

@Data
public class InstantCheckResponse {
    private boolean instant;
    private String fileKey;

    public static InstantCheckResponse hit(String fileKey) {
        InstantCheckResponse r = new InstantCheckResponse();
        r.setInstant(true);
        r.setFileKey(fileKey);
        return r;
    }

    public static InstantCheckResponse miss() {
        InstantCheckResponse r = new InstantCheckResponse();
        r.setInstant(false);
        return r;
    }
}
```

UploadInitResponse:
```java
package com.storage.dto.response;

import lombok.Data;
import java.util.List;

@Data
public class UploadInitResponse {
    private String uploadId;
    private String fileKey;
    private int chunkCount;
    private long chunkSize;
    private List<PresignedUrlItem> presignedUrls;
}
```

UploadProgressResponse:
```java
package com.storage.dto.response;

import lombok.Data;
import java.util.List;

@Data
public class UploadProgressResponse {
    private String uploadId;
    private String fileKey;
    private int chunkCount;
    private List<Integer> uploadedParts;
    private String status;
}
```

ChunkUploadResponse:
```java
package com.storage.dto.response;

import lombok.Data;

@Data
public class ChunkUploadResponse {
    private int partNumber;
    private String etag;
}
```

PresignedUrlItem:
```java
package com.storage.dto.response;

import lombok.Data;

@Data
public class PresignedUrlItem {
    private int partNumber;
    private String uploadUrl;
}
```

FileDownloadUrlResponse:
```java
package com.storage.dto.response;

import lombok.Data;

@Data
public class FileDownloadUrlResponse {
    private String downloadUrl;
    private long expiresIn;
}
```

FileDetailResponse:
```java
package com.storage.dto.response;

import lombok.Data;

@Data
public class FileDetailResponse {
    private String fileKey;
    private String fileName;
    private Long fileSize;
    private String fileMd5;
    private String contentType;
    private String bucket;
    private String path;
    private Integer status;
    private String createdAt;
    private String updatedAt;
}
```

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "feat: DTO 定义 - 请求和响应对象"
```

---

### Task 9: Bucket 管理 API

**Files:**
- Create: `src/main/java/com/storage/controller/BucketController.java`

- [ ] **Step 1: 创建 BucketController**

```java
package com.storage.controller;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.Bucket;
import com.amazonaws.services.s3.model.CreateBucketRequest;
import com.storage.common.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/v1/bucket")
@Tag(name = "Bucket 管理")
public class BucketController {

    private final AmazonS3 s3;

    public BucketController(AmazonS3 s3) {
        this.s3 = s3;
    }

    @PostMapping
    @Operation(summary = "创建 Bucket")
    public Result<Map<String, Object>> create(@RequestBody Map<String, String> body) {
        String bucketName = body.get("bucketName");
        boolean created = false;
        if (!s3.doesBucketExistV2(bucketName)) {
            s3.createBucket(new CreateBucketRequest(bucketName));
            created = true;
        }
        Map<String, Object> data = new HashMap<>();
        data.put("bucketName", bucketName);
        data.put("created", created);
        return Result.success(data);
    }

    @GetMapping("/{bucketName}")
    @Operation(summary = "检查 Bucket 是否存在")
    public Result<Map<String, Object>> check(@PathVariable String bucketName) {
        Map<String, Object> data = new HashMap<>();
        data.put("bucketName", bucketName);
        data.put("exists", s3.doesBucketExistV2(bucketName));
        return Result.success(data);
    }

    @GetMapping("/list")
    @Operation(summary = "列出所有 Bucket")
    public Result<Map<String, Object>> list() {
        List<Bucket> buckets = s3.listBuckets();
        List<Map<String, Object>> list = buckets.stream().map(b -> {
            Map<String, Object> item = new HashMap<>();
            item.put("name", b.getName());
            item.put("createdAt", b.getCreationDate());
            return item;
        }).collect(Collectors.toList());
        Map<String, Object> data = new HashMap<>();
        data.put("buckets", list);
        return Result.success(data);
    }
}
```

- [ ] **Step 2: 验证编译通过**

Run: `cd /Users/csm/Desktop/Project/storage && mvn compile -q`
Expected: BUILD SUCCESS

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "feat: Bucket 管理 API - 创建/检查/列表"
```

---

### Task 10: 秒传检查 + 小文件上传 API

**Files:**
- Create: `src/main/java/com/storage/service/FileService.java`
- Create: `src/main/java/com/storage/service/impl/FileServiceImpl.java`
- Create: `src/main/java/com/storage/controller/FileController.java`

- [ ] **Step 1: 创建 FileService 接口**

```java
package com.storage.service;

import com.storage.dto.request.InstantCheckRequest;
import com.storage.dto.request.FileQueryRequest;
import com.storage.dto.response.InstantCheckResponse;
import com.storage.dto.response.FileDetailResponse;
import com.storage.dto.response.FileDownloadUrlResponse;
import com.storage.entity.FileEntity;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;

public interface FileService {
    InstantCheckResponse instantCheck(InstantCheckRequest request);
    Map<String, Object> upload(MultipartFile file, String bucket, String path, String fileMd5, String callbackUrl);
    void download(String fileKey, javax.servlet.http.HttpServletRequest request, javax.servlet.http.HttpServletResponse response);
    FileDownloadUrlResponse getDownloadUrl(String fileKey);
    void delete(String fileKey);
    Map<String, Object> list(FileQueryRequest request);
    FileDetailResponse detail(String fileKey);
    Map<String, Object> directories(String bucket, String path);
    FileEntity getAndValidateCompleted(String fileKey);
}
```

- [ ] **Step 2: 创建 FileServiceImpl**

```java
package com.storage.service.impl;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.InstantCheckRequest;
import com.storage.dto.request.FileQueryRequest;
import com.storage.dto.response.InstantCheckResponse;
import com.storage.dto.response.FileDetailResponse;
import com.storage.dto.response.FileDownloadUrlResponse;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.FileService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class FileServiceImpl implements FileService {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final AmazonS3 s3;
    private final S3Config s3Config;

    public FileServiceImpl(FileMapper fileMapper, ChunkMapper chunkMapper, AmazonS3 s3, S3Config s3Config) {
        this.fileMapper = fileMapper;
        this.chunkMapper = chunkMapper;
        this.s3 = s3;
        this.s3Config = s3Config;
    }

    @Override
    public InstantCheckResponse instantCheck(InstantCheckRequest request) {
        FileEntity existing = findCompletedFile(request.getFileMd5(), request.getBucket(), request.getPath());
        if (existing != null) {
            log.info("秒传命中: fileKey={}, md5={}, bucket={}, path={}", existing.getFileKey(), request.getFileMd5(), request.getBucket(), request.getPath());
            return InstantCheckResponse.hit(existing.getFileKey());
        }
        return InstantCheckResponse.miss();
    }

    @Override
    public Map<String, Object> upload(MultipartFile file, String bucket, String path, String fileMd5, String callbackUrl) {
        FileEntity existing = findCompletedFile(fileMd5, bucket, path);
        if (existing != null) {
            log.info("小文件秒传命中: fileKey={}", existing.getFileKey());
            Map<String, Object> data = new HashMap<>();
            data.put("fileKey", existing.getFileKey());
            data.put("fileName", existing.getFileName());
            data.put("fileSize", existing.getFileSize());
            data.put("bucket", existing.getBucket());
            data.put("path", existing.getPath());
            return data;
        }

        ensureBucketExists(bucket);
        String fileKey = UUID.randomUUID().toString().replace("-", "");
        String ext = getExtension(file.getOriginalFilename());
        String objectKey = (path != null && !path.isEmpty()) ? path + "/" + fileKey + "." + ext : fileKey + "." + ext;

        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(file.getSize());
        metadata.setContentType(file.getContentType());

        try {
            s3.putObject(bucket, objectKey, file.getInputStream(), metadata);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        FileEntity entity = new FileEntity();
        entity.setFileKey(fileKey);
        entity.setFileName(file.getOriginalFilename());
        entity.setFileMd5(fileMd5);
        entity.setFileSize(file.getSize());
        entity.setContentType(file.getContentType());
        entity.setBucket(bucket);
        entity.setPath(path != null ? path : "");
        entity.setObjectKey(objectKey);
        entity.setStatus(1);
        entity.setCallbackUrl(callbackUrl != null ? callbackUrl : "");
        entity.setUploadId("");
        fileMapper.insert(entity);

        Map<String, Object> data = new HashMap<>();
        data.put("fileKey", fileKey);
        data.put("fileName", entity.getFileName());
        data.put("fileSize", entity.getFileSize());
        data.put("bucket", entity.getBucket());
        data.put("path", entity.getPath());
        return data;
    }

    @Override
    public void download(String fileKey, HttpServletRequest request, HttpServletResponse response) {
        FileEntity file = getAndValidateCompleted(fileKey);
        String rangeHeader = request.getHeader("Range");

        GetObjectRequest getRequest = new GetObjectRequest(file.getBucket(), file.getObjectKey());
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            getRequest.setRange(rangeHeader);
        }

        S3Object s3Object;
        try {
            s3Object = s3.getObject(getRequest);
        } catch (AmazonS3Exception e) {
            if ("NoSuchKey".equals(e.getErrorCode())) {
                log.error("数据不一致: fileKey={} DB存在但S3对象不存在", fileKey);
                throw new BusinessException(ErrorCode.S3_ERROR);
            }
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        try (InputStream in = s3Object.getObjectContent(); OutputStream out = response.getOutputStream()) {
            response.setContentType(file.getContentType());
            response.setHeader("Content-Disposition", "attachment; filename=\"" + file.getFileName() + "\"");
            response.setHeader("Accept-Ranges", "bytes");

            if (rangeHeader != null) {
                response.setStatus(HttpServletResponse.SC_PARTIAL_CONTENT);
                response.setHeader("Content-Range", s3Object.getObjectMetadata().getContentRange());
            }

            long contentLength = s3Object.getObjectMetadata().getContentLength();
            response.setContentLengthLong(contentLength);

            byte[] buffer = new byte[8192];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            out.flush();
        } catch (IOException e) {
            log.error("下载流式传输异常: fileKey={}", fileKey, e);
        }
    }

    @Override
    public FileDownloadUrlResponse getDownloadUrl(String fileKey) {
        FileEntity file = getAndValidateCompleted(fileKey);
        Date expiration = new Date(System.currentTimeMillis() + s3Config.getPresign().getDownloadExpiration());
        URL url = s3.generatePresignedUrl(file.getBucket(), file.getObjectKey(), expiration);

        FileDownloadUrlResponse resp = new FileDownloadUrlResponse();
        resp.setDownloadUrl(url.toString());
        resp.setExpiresIn(s3Config.getPresign().getDownloadExpiration() / 1000);
        return resp;
    }

    @Override
    public void delete(String fileKey) {
        FileEntity file = findByFileKey(fileKey);
        if (file.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FILE_UPLOADING);
        }
        s3.deleteObject(file.getBucket(), file.getObjectKey());
        chunkMapper.delete(new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, file.getId()));
        fileMapper.deleteById(file.getId());
        log.info("文件已删除: fileKey={}", fileKey);
    }

    @Override
    public Map<String, Object> list(FileQueryRequest request) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        if (request.getBucket() != null) wrapper.eq(FileEntity::getBucket, request.getBucket());
        if (request.getPath() != null) wrapper.likeRight(FileEntity::getPath, request.getPath());
        if (request.getContentType() != null) wrapper.like(FileEntity::getContentType, request.getContentType());
        if (request.getStatus() != null) wrapper.eq(FileEntity::getStatus, request.getStatus());
        wrapper.orderByDesc(FileEntity::getCreatedAt);

        IPage<FileEntity> page = fileMapper.selectPage(new Page<>(request.getPage(), request.getSize()), wrapper);
        List<Map<String, Object>> records = page.getRecords().stream().map(f -> {
            Map<String, Object> item = new HashMap<>();
            item.put("fileKey", f.getFileKey());
            item.put("fileName", f.getFileName());
            item.put("fileSize", f.getFileSize());
            item.put("contentType", f.getContentType());
            item.put("bucket", f.getBucket());
            item.put("path", f.getPath());
            item.put("status", f.getStatus());
            item.put("createdAt", formatDateTime(f.getCreatedAt()));
            return item;
        }).collect(Collectors.toList());

        Map<String, Object> data = new HashMap<>();
        data.put("total", page.getTotal());
        data.put("page", request.getPage());
        data.put("size", request.getSize());
        data.put("records", records);
        return data;
    }

    @Override
    public FileDetailResponse detail(String fileKey) {
        FileEntity file = findByFileKey(fileKey);
        FileDetailResponse resp = new FileDetailResponse();
        resp.setFileKey(file.getFileKey());
        resp.setFileName(file.getFileName());
        resp.setFileSize(file.getFileSize());
        resp.setFileMd5(file.getFileMd5());
        resp.setContentType(file.getContentType());
        resp.setBucket(file.getBucket());
        resp.setPath(file.getPath());
        resp.setStatus(file.getStatus());
        resp.setCreatedAt(formatDateTime(file.getCreatedAt()));
        resp.setUpdatedAt(formatDateTime(file.getUpdatedAt()));
        return resp;
    }

    @Override
    public Map<String, Object> directories(String bucket, String path) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getBucket, bucket);
        wrapper.eq(FileEntity::getStatus, 1);
        if (path != null && !path.isEmpty()) {
            wrapper.likeRight(FileEntity::getPath, path + "/");
        }
        wrapper.select(FileEntity::getPath);

        List<FileEntity> files = fileMapper.selectList(wrapper);
        Set<String> dirs = new LinkedHashSet<>();
        String prefix = (path != null && !path.isEmpty()) ? path + "/" : "";
        int prefixLen = prefix.length();

        for (FileEntity f : files) {
            String p = f.getPath();
            if (p.length() <= prefixLen) continue;
            String remaining = p.substring(prefixLen);
            int slashIdx = remaining.indexOf('/');
            String dirName = (slashIdx > 0) ? remaining.substring(0, slashIdx) : remaining;
            String dirPath = prefix + dirName;
            dirs.add(dirName + "|" + dirPath);
        }

        List<Map<String, String>> directories = dirs.stream().map(d -> {
            String[] parts = d.split("\\|");
            Map<String, String> item = new HashMap<>();
            item.put("name", parts[0]);
            item.put("path", parts[1]);
            return item;
        }).collect(Collectors.toList());

        Map<String, Object> data = new HashMap<>();
        data.put("directories", directories);
        return data;
    }

    @Override
    public FileEntity getAndValidateCompleted(String fileKey) {
        FileEntity file = findByFileKey(fileKey);
        if (file.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FILE_UPLOADING);
        }
        return file;
    }

    FileEntity findCompletedFile(String fileMd5, String bucket, String path) {
        return fileMapper.selectOne(new LambdaQueryWrapper<FileEntity>()
                .eq(FileEntity::getFileMd5, fileMd5)
                .eq(FileEntity::getBucket, bucket)
                .eq(FileEntity::getPath, path != null ? path : "")
                .eq(FileEntity::getStatus, 1)
                .last("LIMIT 1"));
    }

    FileEntity findByFileKey(String fileKey) {
        FileEntity file = fileMapper.selectOne(new LambdaQueryWrapper<FileEntity>()
                .eq(FileEntity::getFileKey, fileKey));
        if (file == null) throw new BusinessException(ErrorCode.FILE_NOT_FOUND);
        return file;
    }

    void ensureBucketExists(String bucket) {
        if (!s3.doesBucketExistV2(bucket)) {
            s3.createBucket(bucket);
            log.info("Bucket 已自动创建: {}", bucket);
        }
    }

    String getExtension(String fileName) {
        if (fileName == null) return "bin";
        int dot = fileName.lastIndexOf('.');
        return (dot > 0) ? fileName.substring(dot + 1) : "bin";
    }

    String formatDateTime(LocalDateTime dt) {
        return dt != null ? dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) : null;
    }
}
```

- [ ] **Step 3: 创建 FileController**

```java
package com.storage.controller;

import com.storage.common.Result;
import com.storage.dto.request.InstantCheckRequest;
import com.storage.dto.request.FileQueryRequest;
import com.storage.dto.response.InstantCheckResponse;
import com.storage.dto.response.FileDetailResponse;
import com.storage.dto.response.FileDownloadUrlResponse;
import com.storage.service.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.validation.Valid;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/file")
@Tag(name = "文件管理")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    @PostMapping("/instant")
    @Operation(summary = "秒传检查")
    public Result<InstantCheckResponse> instantCheck(@Valid @RequestBody InstantCheckRequest request) {
        return Result.success(fileService.instantCheck(request));
    }

    @PostMapping("/upload")
    @Operation(summary = "小文件直接上传")
    public Result<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                              @RequestParam("bucket") String bucket,
                                              @RequestParam(value = "path", required = false) String path,
                                              @RequestParam("fileMd5") String fileMd5,
                                              @RequestParam(value = "callbackUrl", required = false) String callbackUrl) {
        return Result.success(fileService.upload(file, bucket, path, fileMd5, callbackUrl));
    }

    @GetMapping("/download/{fileKey}")
    @Operation(summary = "代理流式下载（支持断点）")
    public void download(@PathVariable String fileKey, HttpServletRequest request, HttpServletResponse response) {
        fileService.download(fileKey, request, response);
    }

    @GetMapping("/download-url/{fileKey}")
    @Operation(summary = "获取下载预签名 URL")
    public Result<FileDownloadUrlResponse> getDownloadUrl(@PathVariable String fileKey) {
        return Result.success(fileService.getDownloadUrl(fileKey));
    }

    @DeleteMapping("/{fileKey}")
    @Operation(summary = "删除文件")
    public Result<Void> delete(@PathVariable String fileKey) {
        fileService.delete(fileKey);
        return Result.success();
    }

    @GetMapping("/list")
    @Operation(summary = "文件列表查询")
    public Result<Map<String, Object>> list(FileQueryRequest request) {
        return Result.success(fileService.list(request));
    }

    @GetMapping("/{fileKey}")
    @Operation(summary = "查询文件详情")
    public Result<FileDetailResponse> detail(@PathVariable String fileKey) {
        return Result.success(fileService.detail(fileKey));
    }

    @GetMapping("/directories")
    @Operation(summary = "目录浏览")
    public Result<Map<String, Object>> directories(@RequestParam("bucket") String bucket,
                                                    @RequestParam(value = "path", required = false) String path) {
        return Result.success(fileService.directories(bucket, path));
    }
}
```

- [ ] **Step 4: 验证编译通过**

Run: `cd /Users/csm/Desktop/Project/storage && mvn compile -q`
Expected: BUILD SUCCESS

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: 秒传检查 + 小文件上传 + 文件管理 API"
```

---

### Task 11: 分片上传初始化 API

**Files:**
- Create: `src/main/java/com/storage/service/UploadService.java`
- Create: `src/main/java/com/storage/service/impl/UploadServiceImpl.java`
- Create: `src/main/java/com/storage/service/PresignService.java`
- Create: `src/main/java/com/storage/service/impl/PresignServiceImpl.java`

- [ ] **Step 1: 创建 UploadService 接口**

```java
package com.storage.service;

import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.UploadInitResponse;
import com.storage.dto.response.UploadProgressResponse;
import com.storage.dto.response.ChunkUploadResponse;
import com.storage.entity.FileEntity;
import org.springframework.web.multipart.MultipartFile;

public interface UploadService {
    UploadInitResponse init(UploadInitRequest request);
    ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file);
    String complete(String uploadId);
    UploadProgressResponse progress(String uploadId);
    void cancel(String uploadId);
    FileEntity findByUploadId(String uploadId);
}
```

- [ ] **Step 2: 创建 PresignService 接口**

```java
package com.storage.service;

import com.storage.dto.request.PartCompleteRequest;
import com.storage.dto.request.PresignRefreshRequest;
import com.storage.dto.response.PresignedUrlItem;
import java.util.List;

public interface PresignService {
    boolean partComplete(PartCompleteRequest request);
    String presignComplete(String uploadId);
    List<PresignedUrlItem> refreshUrls(PresignRefreshRequest request);
}
```

- [ ] **Step 3: 创建 UploadServiceImpl**

```java
package com.storage.service.impl;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.UploadInitRequest;
import com.storage.dto.response.*;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.FileService;
import com.storage.service.UploadService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@Slf4j
@Service
public class UploadServiceImpl implements UploadService {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final AmazonS3 s3;
    private final S3Config s3Config;
    private final FileService fileService;

    public UploadServiceImpl(FileMapper fileMapper, ChunkMapper chunkMapper, AmazonS3 s3, S3Config s3Config, FileService fileService) {
        this.fileMapper = fileMapper;
        this.chunkMapper = chunkMapper;
        this.s3 = s3;
        this.s3Config = s3Config;
        this.fileService = fileService;
    }

    @Override
    public UploadInitResponse init(UploadInitRequest request) {
        FileEntity existing = fileService.findCompletedFile(request.getFileMd5(), request.getBucket(), request.getPath());
        if (existing != null) {
            UploadInitResponse resp = new UploadInitResponse();
            resp.setFileKey(existing.getFileKey());
            return resp;
        }

        fileService.ensureBucketExists(request.getBucket());

        String fileKey = UUID.randomUUID().toString().replace("-", "");
        String ext = fileService.getExtension(request.getFileName());
        String objectKey = (request.getPath() != null && !request.getPath().isEmpty())
                ? request.getPath() + "/" + fileKey + "." + ext : fileKey + "." + ext;

        InitiateMultipartUploadResult initResult = s3.initiateMultipartUpload(
                new InitiateMultipartUploadRequest(request.getBucket(), objectKey));
        String uploadId = initResult.getUploadId();

        long chunkSize = request.getChunkSize() != null ? request.getChunkSize() : s3Config.getPresign().getUploadExpiration();
        int chunkCount = (int) Math.ceil((double) request.getFileSize() / chunkSize);

        FileEntity fileEntity = new FileEntity();
        fileEntity.setFileKey(fileKey);
        fileEntity.setFileName(request.getFileName());
        fileEntity.setFileMd5(request.getFileMd5());
        fileEntity.setFileSize(request.getFileSize());
        fileEntity.setContentType(request.getContentType() != null ? request.getContentType() : "application/octet-stream");
        fileEntity.setBucket(request.getBucket());
        fileEntity.setPath(request.getPath() != null ? request.getPath() : "");
        fileEntity.setObjectKey(objectKey);
        fileEntity.setStatus(0);
        fileEntity.setUploadId(uploadId);
        fileEntity.setCallbackUrl(request.getCallbackUrl() != null ? request.getCallbackUrl() : "");
        fileMapper.insert(fileEntity);

        for (int i = 1; i <= chunkCount; i++) {
            ChunkEntity chunk = new ChunkEntity();
            chunk.setUploadId(uploadId);
            chunk.setFileId(fileEntity.getId());
            chunk.setPartNumber(i);
            chunk.setChunkSize(0L);
            chunk.setStatus(0);
            chunkMapper.insert(chunk);
        }

        UploadInitResponse resp = new UploadInitResponse();
        resp.setUploadId(uploadId);
        resp.setFileKey(fileKey);
        resp.setChunkCount(chunkCount);
        resp.setChunkSize(chunkSize);
        return resp;
    }

    @Override
    public ChunkUploadResponse uploadChunk(String uploadId, int partNumber, MultipartFile file) {
        FileEntity fileEntity = findByUploadId(uploadId);
        if (fileEntity.getStatus() == 1) {
            ChunkUploadResponse resp = new ChunkUploadResponse();
            resp.setPartNumber(partNumber);
            resp.setEtag("");
            return resp;
        }

        ChunkEntity chunk = chunkMapper.selectOne(new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId())
                .eq(ChunkEntity::getPartNumber, partNumber));
        if (chunk == null) throw new BusinessException(ErrorCode.INVALID_PART_NUMBER);
        if (chunk.getStatus() == 1) {
            ChunkUploadResponse resp = new ChunkUploadResponse();
            resp.setPartNumber(partNumber);
            resp.setEtag(chunk.getEtag());
            return resp;
        }

        try {
            UploadPartResult result = s3.uploadPart(new UploadPartRequest()
                    .withBucketName(fileEntity.getBucket())
                    .withKey(fileEntity.getObjectKey())
                    .withUploadId(uploadId)
                    .withPartNumber(partNumber)
                    .withInputStream(file.getInputStream())
                    .withPartSize(file.getSize()));

            chunk.setEtag(result.getETag());
            chunk.setChunkSize(file.getSize());
            chunk.setStatus(1);
            chunkMapper.updateById(chunk);

            ChunkUploadResponse resp = new ChunkUploadResponse();
            resp.setPartNumber(partNumber);
            resp.setEtag(result.getETag());
            return resp;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.S3_ERROR);
        }
    }

    @Override
    public String complete(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);
        if (fileEntity.getStatus() == 1) {
            return fileEntity.getFileKey();
        }

        List<ChunkEntity> chunks = chunkMapper.selectList(new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId())
                .orderByAsc(ChunkEntity::getPartNumber));

        for (ChunkEntity c : chunks) {
            if (c.getStatus() != 1) throw new BusinessException(ErrorCode.PARTS_NOT_COMPLETE);
        }

        List<PartETag> partETags = new ArrayList<>();
        for (ChunkEntity c : chunks) {
            partETags.add(new PartETag(c.getPartNumber(), c.getEtag()));
        }

        s3.completeMultipartUpload(new CompleteMultipartUploadRequest(
                fileEntity.getBucket(), fileEntity.getObjectKey(), uploadId, partETags));

        fileEntity.setStatus(1);
        fileMapper.updateById(fileEntity);
        log.info("代理模式上传完成: fileKey={}", fileEntity.getFileKey());
        return fileEntity.getFileKey();
    }

    @Override
    public UploadProgressResponse progress(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);
        int totalChunks = (int) chunkMapper.selectCount(new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId()));
        List<Integer> uploadedParts = chunkMapper.selectUploadedPartNumbers(fileEntity.getId());

        UploadProgressResponse resp = new UploadProgressResponse();
        resp.setUploadId(uploadId);
        resp.setFileKey(fileEntity.getFileKey());
        resp.setChunkCount(totalChunks);
        resp.setUploadedParts(uploadedParts);
        resp.setStatus(fileEntity.getStatus() == 1 ? "completed" : "uploading");
        return resp;
    }

    @Override
    public void cancel(String uploadId) {
        FileEntity fileEntity = findByUploadId(uploadId);
        s3.abortMultipartUpload(new AbortMultipartUploadRequest(
                fileEntity.getBucket(), fileEntity.getObjectKey(), uploadId));
        chunkMapper.delete(new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, fileEntity.getId()));
        fileMapper.deleteById(fileEntity.getId());
        log.info("上传已取消: uploadId={}", uploadId);
    }

    @Override
    public FileEntity findByUploadId(String uploadId) {
        FileEntity file = fileMapper.selectOne(new LambdaQueryWrapper<FileEntity>()
                .eq(FileEntity::getUploadId, uploadId));
        if (file == null) throw new BusinessException(ErrorCode.UPLOAD_NOT_FOUND);
        return file;
    }
}
```

- [ ] **Step 4: 创建 PresignServiceImpl**

```java
package com.storage.service.impl;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.PartCompleteRequest;
import com.storage.dto.request.PresignRefreshRequest;
import com.storage.dto.response.PresignedUrlItem;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.PresignService;
import com.storage.service.UploadService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class PresignServiceImpl implements PresignService {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final AmazonS3 s3;
    private final S3Config s3Config;
    private final UploadService uploadService;

    public PresignServiceImpl(FileMapper fileMapper, ChunkMapper chunkMapper, AmazonS3 s3, S3Config s3Config, UploadService uploadService) {
        this.fileMapper = fileMapper;
        this.chunkMapper = chunkMapper;
        this.s3 = s3;
        this.s3Config = s3Config;
        this.uploadService = uploadService;
    }

    @Override
    public boolean partComplete(PartCompleteRequest request) {
        FileEntity fileEntity = uploadService.findByUploadId(request.getUploadId());
        if (fileEntity.getStatus() == 1) return true;

        ChunkEntity chunk = chunkMapper.selectOne(new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId())
                .eq(ChunkEntity::getPartNumber, request.getPartNumber()));
        if (chunk == null) throw new BusinessException(ErrorCode.INVALID_PART_NUMBER);

        if (chunk.getStatus() != 1) {
            chunk.setStatus(1);
            chunk.setEtag(request.getEtag());
            if (request.getChunkMd5() != null) chunk.setChunkMd5(request.getChunkMd5());
            chunkMapper.updateById(chunk);
        }

        int uploadedCount = chunkMapper.countUploadedParts(fileEntity.getId());
        int totalCount = (int) chunkMapper.selectCount(new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId()));

        if (uploadedCount == totalCount) {
            int affected = fileMapper.updateStatusToCompleted(fileEntity.getId());
            if (affected > 0) {
                try {
                    List<ChunkEntity> chunks = chunkMapper.selectList(new LambdaQueryWrapper<ChunkEntity>()
                            .eq(ChunkEntity::getFileId, fileEntity.getId())
                            .orderByAsc(ChunkEntity::getPartNumber));
                    List<PartETag> partETags = new ArrayList<>();
                    for (ChunkEntity c : chunks) partETags.add(new PartETag(c.getPartNumber(), c.getEtag()));

                    s3.completeMultipartUpload(new CompleteMultipartUploadRequest(
                            fileEntity.getBucket(), fileEntity.getObjectKey(), request.getUploadId(), partETags));
                    log.info("预签名自动完成: fileKey={}", fileEntity.getFileKey());
                    return true;
                } catch (Exception e) {
                    fileMapper.updateStatusToUploading(fileEntity.getId());
                    log.error("自动完成S3合并失败，已回滚状态: uploadId={}", request.getUploadId(), e);
                    throw new BusinessException(ErrorCode.S3_ERROR);
                }
            }
        }
        return false;
    }

    @Override
    public String presignComplete(String uploadId) {
        FileEntity fileEntity = uploadService.findByUploadId(uploadId);
        if (fileEntity.getStatus() == 1) return fileEntity.getFileKey();

        List<ChunkEntity> chunks = chunkMapper.selectList(new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId())
                .orderByAsc(ChunkEntity::getPartNumber));
        for (ChunkEntity c : chunks) {
            if (c.getStatus() != 1) throw new BusinessException(ErrorCode.PARTS_NOT_COMPLETE);
        }

        List<PartETag> partETags = new ArrayList<>();
        for (ChunkEntity c : chunks) partETags.add(new PartETag(c.getPartNumber(), c.getEtag()));

        int affected = fileMapper.updateStatusToCompleted(fileEntity.getId());
        if (affected == 0) return fileEntity.getFileKey();

        try {
            s3.completeMultipartUpload(new CompleteMultipartUploadRequest(
                    fileEntity.getBucket(), fileEntity.getObjectKey(), uploadId, partETags));
        } catch (Exception e) {
            fileMapper.updateStatusToUploading(fileEntity.getId());
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        log.info("预签名兜底完成: fileKey={}", fileEntity.getFileKey());
        return fileEntity.getFileKey();
    }

    @Override
    public List<PresignedUrlItem> refreshUrls(PresignRefreshRequest request) {
        FileEntity fileEntity = uploadService.findByUploadId(request.getUploadId());
        if (fileEntity.getStatus() == 1) throw new BusinessException(ErrorCode.UPLOAD_EXPIRED_OR_COMPLETED);

        LambdaQueryWrapper<ChunkEntity> wrapper = new LambdaQueryWrapper<ChunkEntity>()
                .eq(ChunkEntity::getFileId, fileEntity.getId())
                .eq(ChunkEntity::getStatus, 0);
        if (request.getPartNumbers() != null && !request.getPartNumbers().isEmpty()) {
            wrapper.in(ChunkEntity::getPartNumber, request.getPartNumbers());
        }

        List<ChunkEntity> pendingChunks = chunkMapper.selectList(wrapper);
        Date expiration = new Date(System.currentTimeMillis() + s3Config.getPresign().getUploadExpiration());

        return pendingChunks.stream().map(chunk -> {
            URL url = s3.generatePresignedUrl(fileEntity.getBucket(), fileEntity.getObjectKey(), expiration,
                    com.amazonaws.HttpMethod.PUT);
            PresignedUrlItem item = new PresignedUrlItem();
            item.setPartNumber(chunk.getPartNumber());
            item.setUploadUrl(url.toString());
            return item;
        }).collect(Collectors.toList());
    }
}
```

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "feat: 分片上传服务 - UploadService, PresignService"
```

---

### Task 12: 分片上传 Controller

**Files:**
- Create: `src/main/java/com/storage/controller/UploadController.java`

- [ ] **Step 1: 创建 UploadController**

```java
package com.storage.controller;

import com.storage.common.Result;
import com.storage.dto.request.*;
import com.storage.dto.response.*;
import com.storage.service.PresignService;
import com.storage.service.UploadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import javax.validation.Valid;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/v1/upload")
@Tag(name = "分片上传")
public class UploadController {

    private final UploadService uploadService;
    private final PresignService presignService;

    public UploadController(UploadService uploadService, PresignService presignService) {
        this.uploadService = uploadService;
        this.presignService = presignService;
    }

    @PostMapping("/init")
    @Operation(summary = "初始化分片上传")
    public Result<UploadInitResponse> init(@Valid @RequestBody UploadInitRequest request) {
        UploadInitResponse resp = uploadService.init(request);
        if ("presign".equals(request.getUploadMode())) {
            PresignRefreshRequest refreshReq = new PresignRefreshRequest();
            refreshReq.setUploadId(resp.getUploadId());
            resp.setPresignedUrls(presignService.refreshUrls(refreshReq));
        }
        return Result.success(resp);
    }

    @PostMapping("/chunk")
    @Operation(summary = "代理模式 - 上传分片")
    public Result<ChunkUploadResponse> uploadChunk(@RequestParam("uploadId") String uploadId,
                                                    @RequestParam("partNumber") int partNumber,
                                                    @RequestParam("file") MultipartFile file) {
        return Result.success(uploadService.uploadChunk(uploadId, partNumber, file));
    }

    @PostMapping("/complete")
    @Operation(summary = "代理模式 - 完成上传")
    public Result<Map<String, Object>> complete(@Valid @RequestBody PresignCompleteRequest request) {
        String fileKey = uploadService.complete(request.getUploadId());
        Map<String, Object> data = new java.util.HashMap<>();
        data.put("fileKey", fileKey);
        return Result.success(data);
    }

    @PostMapping("/presign/part-complete")
    @Operation(summary = "预签名模式 - 分片上传通知")
    public Result<Map<String, Object>> partComplete(@Valid @RequestBody PartCompleteRequest request) {
        boolean autoCompleted = presignService.partComplete(request);
        Map<String, Object> data = new java.util.HashMap<>();
        data.put("autoCompleted", autoCompleted);
        if (autoCompleted) {
            com.storage.entity.FileEntity file = uploadService.findByUploadId(request.getUploadId());
            data.put("fileKey", file.getFileKey());
        }
        return Result.success(data);
    }

    @PostMapping("/presign/complete")
    @Operation(summary = "预签名模式 - 完成上传（兜底）")
    public Result<Map<String, Object>> presignComplete(@Valid @RequestBody PresignCompleteRequest request) {
        String fileKey = presignService.presignComplete(request.getUploadId());
        Map<String, Object> data = new java.util.HashMap<>();
        data.put("fileKey", fileKey);
        return Result.success(data);
    }

    @PostMapping("/presign/refresh")
    @Operation(summary = "预签名模式 - 刷新预签名 URL")
    public Result<Map<String, Object>> refreshUrls(@Valid @RequestBody PresignRefreshRequest request) {
        List<PresignedUrlItem> urls = presignService.refreshUrls(request);
        Map<String, Object> data = new java.util.HashMap<>();
        data.put("presignedUrls", urls);
        return Result.success(data);
    }

    @GetMapping("/progress")
    @Operation(summary = "断点续传查询")
    public Result<UploadProgressResponse> progress(@RequestParam("uploadId") String uploadId) {
        return Result.success(uploadService.progress(uploadId));
    }

    @DeleteMapping("/cancel")
    @Operation(summary = "取消上传")
    public Result<Void> cancel(@RequestParam("uploadId") String uploadId) {
        uploadService.cancel(uploadId);
        return Result.success();
    }
}
```

- [ ] **Step 2: 验证编译通过**

Run: `cd /Users/csm/Desktop/Project/storage && mvn compile -q`
Expected: BUILD SUCCESS

- [ ] **Step 3: Commit**

```bash
git add -A
git commit -m "feat: 分片上传 Controller - 代理/预签名/断点续传/取消"
```

---

### Task 13: 回调通知服务

**Files:**
- Create: `src/main/java/com/storage/service/CallbackService.java`
- Create: `src/main/java/com/storage/service/impl/CallbackServiceImpl.java`

- [ ] **Step 1: 创建 CallbackService 接口**

```java
package com.storage.service;

import com.storage.entity.FileEntity;

public interface CallbackService {
    void notifyCallback(FileEntity file);
}
```

- [ ] **Step 2: 创建 CallbackServiceImpl**

```java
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

@Slf4j
@Service
public class CallbackServiceImpl implements CallbackService {

    private final RestTemplate restTemplate;
    private final int retryTimes;

    public CallbackServiceImpl(RestTemplateBuilder builder, com.storage.config.S3Config s3Config) {
        this.restTemplate = builder.build();
        this.retryTimes = 3;
    }

    @Override
    public void notifyCallback(FileEntity file) {
        if (file.getCallbackUrl() == null || file.getCallbackUrl().isEmpty()) return;

        Map<String, Object> body = new HashMap<>();
        body.put("fileKey", file.getFileKey());
        body.put("fileName", file.getFileName());
        body.put("fileSize", file.getFileSize());
        body.put("bucket", file.getBucket());
        body.put("path", file.getPath());
        body.put("status", file.getStatus());

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

        for (int i = 0; i < retryTimes; i++) {
            try {
                restTemplate.postForEntity(file.getCallbackUrl(), entity, String.class);
                log.info("回调通知成功: fileKey={}, url={}", file.getFileKey(), file.getCallbackUrl());
                return;
            } catch (Exception e) {
                log.warn("回调通知失败(第{}次): fileKey={}, url={}", i + 1, file.getFileKey(), file.getCallbackUrl(), e);
                if (i < retryTimes - 1) {
                    try { Thread.sleep((long) Math.pow(2, i) * 1000); } catch (InterruptedException ignored) {}
                }
            }
        }
        log.error("回调通知最终失败: fileKey={}, url={}", file.getFileKey(), file.getCallbackUrl());
    }
}
```

- [ ] **Step 3: 在 UploadServiceImpl 和 PresignServiceImpl 中集成回调**

在 UploadServiceImpl.complete() 方法的 `fileMapper.updateById(fileEntity)` 之后添加：
```java
new Thread(() -> callbackService.notifyCallback(fileEntity)).start();
```

在 PresignServiceImpl 的自动完成和兜底完成成功后同样添加回调调用。

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "feat: 回调通知服务 - 异步通知 + 重试"
```

---

### Task 14: 过期上传清理定时任务

**Files:**
- Create: `src/main/java/com/storage/scheduler/UploadCleanScheduler.java`

- [ ] **Step 1: 创建清理定时任务**

```java
package com.storage.scheduler;

import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.model.AbortMultipartUploadRequest;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
public class UploadCleanScheduler {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final AmazonS3 s3;

    @Value("${file.upload.expire-hours:24}")
    private int expireHours;

    public UploadCleanScheduler(FileMapper fileMapper, ChunkMapper chunkMapper, AmazonS3 s3) {
        this.fileMapper = fileMapper;
        this.chunkMapper = chunkMapper;
        this.s3 = s3;
    }

    @Scheduled(fixedRate = 3600000)
    public void cleanExpiredUploads() {
        LocalDateTime threshold = LocalDateTime.now().minusHours(expireHours);
        List<FileEntity> expiredFiles = fileMapper.selectList(new LambdaQueryWrapper<FileEntity>()
                .eq(FileEntity::getStatus, 0)
                .lt(FileEntity::getCreatedAt, threshold));

        for (FileEntity file : expiredFiles) {
            try {
                if (file.getUploadId() != null && !file.getUploadId().isEmpty()) {
                    s3.abortMultipartUpload(new AbortMultipartUploadRequest(
                            file.getBucket(), file.getObjectKey(), file.getUploadId()));
                }
                chunkMapper.delete(new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, file.getId()));
                fileMapper.deleteById(file.getId());
                log.info("过期上传已清理: fileKey={}, uploadId={}", file.getFileKey(), file.getUploadId());
            } catch (Exception e) {
                log.error("清理过期上传失败: fileKey={}", file.getFileKey(), e);
            }
        }

        if (!expiredFiles.isEmpty()) {
            log.info("过期上传清理完成: 共清理{}条", expiredFiles.size());
        }
    }
}
```

- [ ] **Step 2: Commit**

```bash
git add -A
git commit -m "feat: 过期上传清理定时任务"
```

---

### Task 15: MyBatis Plus 分页配置

**Files:**
- Modify: `src/main/java/com/storage/config/WebMvcConfig.java`

- [ ] **Step 1: 添加分页插件配置**

在 WebMvcConfig 中添加 MyBatis Plus 分页插件 Bean：

```java
@Bean
public com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor mybatisPlusInterceptor() {
    com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor interceptor =
            new com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor();
    interceptor.addInnerInterceptor(new com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor());
    return interceptor;
}
```

- [ ] **Step 2: Commit**

```bash
git add -A
git commit -m "feat: MyBatis Plus 分页插件配置"
```

---

### Task 16: 编译验证 + 启动测试

- [ ] **Step 1: 完整编译**

Run: `cd /Users/csm/Desktop/Project/storage && mvn clean compile`
Expected: BUILD SUCCESS

- [ ] **Step 2: 启动应用验证**

Run: `cd /Users/csm/Desktop/Project/storage && mvn spring-boot:run`
Expected: 应用启动成功，Flyway 执行迁移，Swagger UI 可访问 http://localhost:8080/swagger-ui.html

- [ ] **Step 3: 验证 Swagger UI**

打开 http://localhost:8080/swagger-ui.html，确认所有 API 文档正确显示。

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "chore: 编译验证 + 启动测试通过"
```

---

### Task 17: 使用文档

**Files:**
- Create: `docs/usage-guide.md`

- [ ] **Step 1: 编写使用文档**

包含以下内容：
- 服务概述和快速开始
- 所有 API 的调用示例（curl 命令）
- 代理模式上传完整示例
- 预签名模式上传完整示例
- 断点续传示例
- 秒传示例
- 下载示例（代理 + 预签名 + 断点）
- 错误码参考表

- [ ] **Step 2: Commit**

```bash
git add -A
git commit -m "docs: 使用文档"
```
