# MinIO 文件服务设计文档

## 1. 概述

基于 MinIO（S3 兼容）的文件存储服务，提供分片上传、断点续传、秒传等核心能力，供其他微服务通过 HTTP REST API 调用。

### 1.1 核心能力

| 能力 | 说明 |
|------|------|
| 小文件直接上传 | 单次请求直接上传，适用于 < 5MB 的文件 |
| 分片上传（代理模式） | 调用方将分片发送到文件服务，文件服务流式转发到 MinIO |
| 分片上传（预签名模式） | 文件服务生成预签名 URL，调用方直传 MinIO |
| 断点续传 | 查询已上传分片列表，跳过已上传部分继续上传 |
| 秒传 | 基于文件 MD5 去重（同一 bucket 同一目录下相同内容视为重复） |
| 上传完成回调 | 大文件上传完成后主动通知调用方 |
| 文件下载 | 代理流式下载 + 预签名下载 URL |
| 文件删除 | 直接删除 S3 对象和元数据记录 |
| 文件列表查询 | 分页查询已上传文件，支持按桶、目录、类型、状态筛选 |
| 目录浏览 | 查询指定桶和路径下的子目录列表 |

### 1.2 技术栈

| 组件 | 选择 | 版本 | 说明 |
|------|------|------|------|
| 语言 | Java | 8 | - |
| 框架 | Spring Boot | 2.7.x | Java 8 兼容的最新稳定版 |
| S3 SDK | AWS SDK for Java | 1.12.x | v1 版本，Java 8 兼容 |
| ORM | MyBatis Plus | 3.5.x | 简化 CRUD，动态 SQL 支持 |
| 数据库迁移 | Flyway | - | Spring Boot starter 管理 |
| API 文档 | springdoc-openapi | 1.7.x | OpenAPI 3.0 规范，Java 8 兼容 |
| 日志 | SLF4J + Logback | - | Spring Boot 默认 |
| 构建 | Maven | - | - |

---

## 2. 整体架构

```
┌─────────────────────────────────────────────────────┐
│                   调用方（其他服务）                    │
└──────┬──────────────────────┬───────────────────────┘
       │ 代理上传              │ 预签名直传
       ▼                      ▼
┌──────────────────────────────────────────────────────┐
│            文件服务 (Spring Boot REST API)             │
│                                                      │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐           │
│  │ 秒传模块  │  │ 分片上传  │  │ 预签名URL │           │
│  └──────────┘  └──────────┘  └──────────┘           │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐           │
│  │ 文件管理  │  │ 分片管理  │  │ 回调通知  │           │
│  └──────────┘  └──────────┘  └──────────┘           │
│                                                      │
│  ┌────────────────────────────────────────┐          │
│  │ 日志拦截器（出入参 + 耗时）              │          │
│  └────────────────────────────────────────┘          │
└──────────┬──────────────────────────┬────────────────┘
           │                          │
           ▼                          ▼
    ┌─────────────┐          ┌──────────────┐
    │   MySQL     │          │   MinIO/S3   │
    │ (元数据)     │          │ (文件存储)    │
    └─────────────┘          └──────────────┘
```

---

## 3. 项目目录结构

```
storage/
├── pom.xml
├── src/
│   └── main/
│       ├── java/com/storage/
│       │   ├── StorageApplication.java
│       │   ├── config/
│       │   │   ├── S3Config.java                 # S3 客户端配置
│       │   │   ├── SwaggerConfig.java            # OpenAPI 文档配置
│       │   │   └── WebMvcConfig.java             # 拦截器注册等
│       │   ├── controller/
│       │   │   ├── FileController.java           # 文件上传/下载/秒传/删除/列表
│       │   │   ├── UploadController.java         # 分片上传/预签名/断点续传
│       │   │   └── BucketController.java         # Bucket 管理
│       │   ├── service/
│       │   │   ├── FileService.java
│       │   │   ├── UploadService.java
│       │   │   ├── PresignService.java
│       │   │   └── impl/
│       │   │       ├── FileServiceImpl.java
│       │   │       ├── UploadServiceImpl.java
│       │   │       └── PresignServiceImpl.java
│       │   ├── mapper/
│       │   │   ├── FileMapper.java               # 文件 Mapper
│       │   │   ├── ChunkMapper.java              # 分片 Mapper
│       │   │   └── xml/
│       │   │       ├── FileMapper.xml            # 文件自定义 SQL
│       │   │       └── ChunkMapper.xml           # 分片自定义 SQL
│       │   ├── entity/
│       │   │   ├── FileEntity.java
│       │   │   └── ChunkEntity.java
│       │   ├── dto/
│       │   │   ├── request/
│       │   │   │   ├── InstantCheckRequest.java
│       │   │   │   ├── UploadInitRequest.java
│       │   │   │   ├── PartCompleteRequest.java
│       │   │   │   ├── PresignRefreshRequest.java
│       │   │   │   ├── PresignCompleteRequest.java
│       │   │   │   ├── PartEtag.java
│       │   │   │   └── FileQueryRequest.java
│       │   │   └── response/
│       │   │       ├── InstantCheckResponse.java
│       │   │       ├── UploadInitResponse.java
│       │   │       ├── UploadProgressResponse.java
│       │   │       ├── ChunkUploadResponse.java
│       │   │       ├── PresignedUrlItem.java
│       │   │       ├── FileDownloadUrlResponse.java
│       │   │       └── FileDetailResponse.java
│       │   ├── common/
│       │   │   ├── Result.java                   # 统一响应封装
│       │   │   ├── ErrorCode.java                # 错误码定义
│       │   │   └── BusinessException.java        # 业务异常
│       │   ├── interceptor/
│       │   │   └── LoggingInterceptor.java       # 日志拦截器
│       │   ├── exception/
│       │   │   └── GlobalExceptionHandler.java   # 全局异常处理
│       │   └── scheduler/
│       │       └── UploadCleanScheduler.java     # 过期上传清理
│       └── resources/
│           ├── application.yml                    # 主配置（环境变量占位）
│           ├── application-dev.yml                # 开发环境默认值
│           └── db/migration/
│               ├── V1__create_file_table.sql
│               └── V2__create_chunk_table.sql
│           └── mapper/
│               ├── FileMapper.xml
│               └── ChunkMapper.xml
└── docs/
    └── usage-guide.md                            # 使用文档
├── Dockerfile.arm64                               # ARM64 架构 Docker 镜像
├── Dockerfile.amd64                               # AMD64 架构 Docker 镜像
└── scripts/
    └── build.sh                                   # 多架构打包脚本
```

---

## 4. 数据模型

### 4.1 文件表 `file`

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT AUTO_INCREMENT | 主键 |
| file_key | VARCHAR(64) UNIQUE | 文件唯一标识（UUID） |
| file_name | VARCHAR(255) | 原始文件名 |
| file_md5 | VARCHAR(32) | 文件内容 MD5（秒传依据，非唯一） |
| file_size | BIGINT | 文件大小（字节） |
| content_type | VARCHAR(128) | MIME 类型 |
| bucket | VARCHAR(64) | MinIO 桶名（上传时指定，用于项目/业务隔离） |
| path | VARCHAR(512) | 文件目录路径（如 images/2024，用于 Object Key 前缀） |
| object_key | VARCHAR(512) | MinIO 对象键（path 非空时：{path}/{uuid}.{ext}，path 为空时：{uuid}.{ext}） |
| status | TINYINT | 0-上传中 1-已完成 |
| upload_id | VARCHAR(128) | S3 Multipart Upload ID（分片上传时使用） |
| callback_url | VARCHAR(512) | 上传完成回调 URL（可选） |
| unique_key | VARCHAR(609) | 生成列：status=1 时为 CONCAT(file_md5,'/',bucket,'/',path)，status=0 时为 NULL，用于条件唯一索引 |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

### 4.2 分片表 `chunk`

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT AUTO_INCREMENT | 主键 |
| upload_id | VARCHAR(128) | S3 Multipart Upload ID |
| file_id | BIGINT | 关联文件 ID（逻辑外键） |
| part_number | INT | 分片序号（从 1 开始） |
| chunk_size | BIGINT | 分片大小 |
| chunk_md5 | VARCHAR(32) | 分片 MD5 |
| etag | VARCHAR(128) | S3 返回的 ETag |
| status | TINYINT | 0-待上传 1-已上传 2-已合并 |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

### 4.3 设计约束

- 不使用物理外键，仅通过 `file_id` 逻辑关联
- `file_md5` 普通索引：支持按 MD5 快速查询
- `unique_key` 唯一索引（条件索引）：仅对 `status=1`（已完成）的记录生效，保证秒传幂等的同时允许同一文件并发上传。实现方式：添加生成列 `unique_key VARCHAR(609) AS (IF(status=1, CONCAT(file_md5,'/',bucket,'/',path), NULL)) STORED`，对 `unique_key` 建唯一索引
- `(bucket, path)` 联合索引支持按目录查询
- `(file_id, part_number)` 唯一索引保证分片不重复
- 所有 DDL 通过 Flyway 迁移管理

### 4.4 秒传数据模型说明

秒传粒度为 **`MD5 + bucket + path`**，即同一目录下相同内容的文件视为重复，不同目录下相同内容的文件视为独立文件。与文件系统行为一致。

- 秒传命中时，直接返回已有文件的 `fileKey`，不创建新记录，不创建新 S3 对象
- 每条 file 记录独立拥有一个 S3 对象，无引用关系
- 删除文件时直接删除 S3 对象和元数据记录，无需引用计数

---

## 5. API 设计

### 5.1 秒传检查

```
POST /api/v1/file/instant
```

请求体：
```json
{
  "fileMd5": "md5hex...",
  "fileName": "test.mp4",
  "fileSize": 104857600,
  "bucket": "my-bucket",
  "path": "images/2024"
}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "instant": true,
    "fileKey": "a1b2c3d4..."
  }
}
```

逻辑：
- 根据 `fileMd5 + bucket + path` 且 `status=1`（已完成）联合查询，命中则直接返回已有文件的 `fileKey`，不创建新记录
- 未命中返回 `instant: false`

---

### 5.2 小文件直接上传

```
POST /api/v1/file/upload
Content-Type: multipart/form-data
```

参数：
| 参数 | 类型 | 说明 |
|------|------|------|
| file | MultipartFile | 文件内容 |
| bucket | String | 目标桶名 |
| path | String | 目录路径（可选，如 images/2024） |
| fileMd5 | String | 文件 MD5 |
| callbackUrl | String | 回调 URL（可选） |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "fileKey": "a1b2c3d4...",
    "fileName": "test.mp4",
    "fileSize": 2048000,
    "bucket": "my-bucket",
    "path": "images/2024"
  }
}
```

逻辑：
- 先检查 `fileMd5 + bucket + path` 且 `status=1` 是否已存在，存在则秒传
- 不存在则检查 Bucket 是否存在，不存在则自动创建
- 调用 S3 `PutObject` 直接上传，Object Key = `path` 非空时 `{path}/{uuid}.{ext}`，为空时 `{uuid}.{ext}`
- 上传成功后写入 `file` 表，状态=已完成

---

### 5.3 初始化分片上传

```
POST /api/v1/upload/init
```

请求体：
```json
{
  "fileName": "test.mp4",
  "fileSize": 104857600,
  "fileMd5": "md5hex...",
  "contentType": "video/mp4",
  "bucket": "my-bucket",
  "path": "videos/2024",
  "chunkSize": 5242880,
  "uploadMode": "proxy",
  "callbackUrl": "https://other-service/callback"
}
```

| 字段 | 必填 | 说明 |
|------|------|------|
| fileName | 是 | 原始文件名 |
| fileSize | 是 | 文件大小 |
| fileMd5 | 是 | 文件 MD5 |
| contentType | 否 | MIME 类型，默认 application/octet-stream |
| bucket | 是 | 目标桶名（项目/业务隔离） |
| path | 否 | 目录路径（如 images/2024），Object Key 前缀 |
| chunkSize | 否 | 分片大小，默认 5MB |
| uploadMode | 是 | proxy（代理模式）或 presign（预签名模式） |
| callbackUrl | 否 | 上传完成回调 URL |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "uploadId": "xxxx-yyyy-zzzz",
    "fileKey": "a1b2c3d4...",
    "chunkCount": 20,
    "chunkSize": 5242880,
    "presignedUrls": [       // 仅 presign 模式返回
      { "partNumber": 1, "uploadUrl": "https://minio..." },
      { "partNumber": 2, "uploadUrl": "https://minio..." }
    ]
  }
}
```

逻辑：
- 先检查 `fileMd5 + bucket + path` 且 `status=1` 是否已存在，存在则秒传直接返回
- 检查 Bucket 是否存在，不存在则自动创建
- 调用 S3 `CreateMultipartUpload` 获取 UploadID
- 计算分片数量，批量创建 `chunk` 记录
- 若 `uploadMode=presign`，为每个分片生成预签名上传 URL
- 创建 `file` 记录，状态=上传中

---

### 5.4 代理模式 - 上传分片

```
POST /api/v1/upload/chunk
Content-Type: multipart/form-data
```

参数：
| 参数 | 类型 | 说明 |
|------|------|------|
| uploadId | String | S3 Upload ID |
| partNumber | Integer | 分片序号 |
| file | MultipartFile | 分片内容 |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "partNumber": 1,
    "etag": "\"abc123...\""
  }
}
```

逻辑：
- 流式读取分片内容，转发到 S3 `UploadPart`
- 流式转发过程中同步计算分片 MD5（使用 `DigestInputStream`），无需额外缓冲
- 记录 ETag 和 chunkMd5，更新 `chunk` 状态为已上传

---

### 5.5 代理模式 - 完成上传

```
POST /api/v1/upload/complete
```

请求体：
```json
{
  "uploadId": "xxxx-yyyy-zzzz"
}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "fileKey": "a1b2c3d4..."
  }
}
```

逻辑：
- 若文件 `status=1`（已完成），直接返回 `fileKey`（幂等，处理调用方重试场景）
- 若文件 `status=0`（上传中），校验所有分片已上传（chunk 表 status=1）
- 从 chunk 表读取所有分片的 PartNumber + ETag，组装 Part 列表
- 调用 S3 `CompleteMultipartUpload` 合并
- 更新 `file` 状态为已完成
- 若配置了 `callbackUrl`，异步发送回调通知

---

### 5.6 预签名模式 - 分片上传通知

```
POST /api/v1/upload/presign/part-complete
```

请求体：
```json
{
  "uploadId": "xxxx-yyyy-zzzz",
  "partNumber": 1,
  "etag": "\"abc123...\"",
  "chunkMd5": "d41d8cd98f00b204e9800998ecf8427e"
}
```

| 字段 | 必填 | 说明 |
|------|------|------|
| uploadId | 是 | S3 Upload ID |
| partNumber | 是 | 分片序号 |
| etag | 是 | S3 返回的 ETag |
| chunkMd5 | 否 | 分片 MD5，用于完整性校验 |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "autoCompleted": false
  }
}
```

当自动完成触发时：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "autoCompleted": true,
    "fileKey": "a1b2c3d4..."
  }
}
```

逻辑：
- 调用方直传 MinIO 成功后，通知文件服务该分片已上传
- 更新 `chunk` 记录的 `status=1`（已上传）、`etag` 和 `chunk_md5`（若提供）
- **自动完成检测**：更新后检查该文件所有分片是否已上传（对比 `chunk` 表中 `status=1` 的记录数与总分片数，初始化时已创建所有 chunk 记录，因此总分片数已知），若全部完成则自动触发 S3 `CompleteMultipartUpload` 合并，更新 `file` 状态为已完成，并异步回调
- 若自动完成触发，响应中返回 `autoCompleted=true` 和 `fileKey`
- 使预签名模式的断点续传进度查询与代理模式一致

> **重要**：调用方必须确保 `part-complete` 通知成功。若通知失败（网络异常等），调用方应重试。若通知一直未到达，chunk 表中该分片仍为 `status=0`，自动完成不会触发，上传将卡在"上传中"状态，最终由过期清理任务回收。

---

### 5.7 预签名模式 - 完成上传（兜底接口）

> 当 `part-complete` 已自动完成合并时，此接口为幂等兜底，直接返回结果。

```
POST /api/v1/upload/presign/complete
```

请求体：
```json
{
  "uploadId": "xxxx-yyyy-zzzz"
}
```

响应同 5.5。

逻辑：
- 若文件 `status=1`（已完成），说明已通过自动完成合并，直接返回 `fileKey`（幂等）
- 若文件 `status=0`（上传中），校验所有分片已上传（chunk 表 status=1），从 chunk 表读取所有分片的 ETag，组装 Part 列表
- 调用 S3 `CompleteMultipartUpload` 合并
- 更新 `file` 状态为已完成
- 异步回调

---

### 5.8 预签名模式 - 刷新预签名 URL

```
POST /api/v1/upload/presign/refresh
```

请求体：
```json
{
  "uploadId": "xxxx-yyyy-zzzz",
  "partNumbers": [3, 5, 7]
}
```

| 字段 | 必填 | 说明 |
|------|------|------|
| uploadId | 是 | S3 Upload ID |
| partNumbers | 否 | 需要刷新的分片序号列表，为空则刷新所有未上传分片 |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "presignedUrls": [
      { "partNumber": 3, "uploadUrl": "https://minio..." },
      { "partNumber": 5, "uploadUrl": "https://minio..." },
      { "partNumber": 7, "uploadUrl": "https://minio..." }
    ]
  }
}
```

逻辑：
- 先检查文件状态，若 `status=1`（已完成）则返回错误码 `10006`（上传已完成）
- 仅允许刷新 `status=0`（待上传）的分片，已上传的分片不生成新 URL
- 若 `partNumbers` 为空，则为所有未上传分片生成新的预签名 URL
- 调用方在预签名 URL 过期（MinIO 返回 403）时使用此接口

---

### 5.9 断点续传查询

```
GET /api/v1/upload/progress?uploadId=xxxx-yyyy-zzzz
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "uploadId": "xxxx-yyyy-zzzz",
    "fileKey": "a1b2c3d4...",
    "chunkCount": 20,
    "uploadedParts": [1, 3, 5, 7],
    "status": "uploading"
  }
}
```

逻辑：
- 两种模式统一查询 `chunk` 表中 `status=1`（已上传）的分片序号
- 代理模式：上传分片时自动更新 chunk 状态
- 预签名模式：调用方上传成功后通过 `/api/v1/upload/presign/part-complete` 通知更新 chunk 状态

---

### 5.10 取消上传

```
DELETE /api/v1/upload/cancel?uploadId=xxxx-yyyy-zzzz
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": null
}
```

逻辑：
- 调用 S3 `AbortMultipartUpload`
- 删除 `chunk` 记录
- 删除 `file` 记录

---

### 5.11 下载文件（代理流式下载）

```
GET /api/v1/file/download/{fileKey}
```

支持 HTTP `Range` 请求头，实现断点下载：

| 请求头 | 说明 |
|--------|------|
| Range | 可选，如 `bytes=0-1023`、`bytes=1048576-` |

| 响应头 | 说明 |
|--------|------|
| Content-Type | 文件 MIME 类型 |
| Content-Disposition | `attachment; filename="xxx"` |
| Content-Length | 本次传输的字节数 |
| Content-Range | Range 请求时返回，如 `bytes 0-1023/104857600` |
| Accept-Ranges | `bytes`，告知客户端支持断点下载 |

逻辑：
- 校验文件 `status=1`（已完成），`status=0`（上传中）的文件拒绝下载，返回错误码 `10008`
- 无 `Range` 头：流式从 S3 读取全部内容返回，HTTP 200
- 有 `Range` 头：将 `Range` 透传给 S3 `GetObject`，返回 `206 Partial Content`
- S3 `GetObject` 原生支持 `Range` 参数，无需额外处理
- 若 S3 返回 `NoSuchKey`（对象被外部删除等），返回错误码 `20001`（S3 操作失败），并记录数据不一致告警日志

---

### 5.12 获取下载预签名 URL

```
GET /api/v1/file/download-url/{fileKey}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "downloadUrl": "https://minio...",
    "expiresIn": 3600
  }
}
```

> **断点下载**：客户端获取预签名 URL 后直连 MinIO，MinIO/S3 原生支持 `Range` 请求头，客户端可直接使用 `Range` 头实现断点下载，无需服务端额外处理。

逻辑：
- 校验文件 `status=1`（已完成），`status=0`（上传中）的文件拒绝生成下载 URL，返回错误码 `10008`

---

### 5.13 删除文件

```
DELETE /api/v1/file/{fileKey}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": null
}
```

逻辑：
- 若文件 `status=0`（上传中），拒绝删除，返回错误码 `10008`
- 调用 S3 `DeleteObject` 删除对象（幂等，对象不存在也返回 204，不报错）
- 删除关联的 `chunk` 记录
- 删除 `file` 记录

---

### 5.14 文件列表查询

```
GET /api/v1/file/list?page=1&size=20&bucket=my-bucket&path=images/2024&contentType=video&status=1
```

| 参数 | 必填 | 说明 |
|------|------|------|
| page | 否 | 页码，默认 1 |
| size | 否 | 每页条数，默认 20 |
| bucket | 否 | 按桶名筛选 |
| path | 否 | 按目录路径筛选（前缀匹配，如 path=images 可匹配 images/2024） |
| contentType | 否 | 按 MIME 类型筛选 |
| status | 否 | 按状态筛选（0-上传中 1-已完成） |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "total": 100,
    "page": 1,
    "size": 20,
    "records": [
      {
        "fileKey": "a1b2c3d4...",
        "fileName": "test.mp4",
        "fileSize": 104857600,
        "contentType": "video/mp4",
        "bucket": "my-bucket",
        "path": "images/2024",
        "status": 1,
        "createdAt": "2026-05-08 10:00:00"
      }
    ]
  }
}
```

---

### 5.15 查询文件详情

```
GET /api/v1/file/{fileKey}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "fileKey": "a1b2c3d4...",
    "fileName": "test.mp4",
    "fileSize": 104857600,
    "fileMd5": "md5hex...",
    "contentType": "video/mp4",
    "bucket": "my-bucket",
    "path": "images/2024",
    "status": 1,
    "createdAt": "2026-05-08 10:00:00",
    "updatedAt": "2026-05-08 10:30:00"
  }
}
```

---

### 5.16 目录浏览

```
GET /api/v1/file/directories?bucket=my-bucket&path=images
```

| 参数 | 必填 | 说明 |
|------|------|------|
| bucket | 是 | 桶名 |
| path | 否 | 父目录路径，为空则查询根目录 |

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "directories": [
      { "name": "2024", "path": "images/2024" },
      { "name": "2025", "path": "images/2025" }
    ]
  }
}
```

逻辑：
- 查询 `file` 表中指定 `bucket` 和 `path` 前缀的记录
- 提取 `path` 中下一级目录名称，去重返回
- 例如 `path=images`，返回 `images/` 下的直接子目录

---

### 5.17 Bucket 管理

> 上传文件时若 Bucket 不存在会自动创建，以下 API 用于显式管理。

#### 创建 Bucket

```
POST /api/v1/bucket
```

请求体：
```json
{
  "bucketName": "my-bucket"
}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": { "bucketName": "my-bucket", "created": true }
}
```

逻辑：
- 调用 S3 `createBucket`，若已存在则返回 `created: false`

#### 检查 Bucket 是否存在

```
GET /api/v1/bucket/{bucketName}
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": { "bucketName": "my-bucket", "exists": true }
}
```

#### 列出所有 Bucket

```
GET /api/v1/bucket/list
```

响应：
```json
{
  "code": 0,
  "message": "success",
  "data": {
    "buckets": [
      { "name": "my-bucket", "createdAt": "2026-05-08 10:00:00" }
    ]
  }
}
```

---

## 6. 核心流程

### 6.1 小文件上传流程

```
调用方                          文件服务                        MinIO
  │──秒传检查(md5)────────────→│                              │
  │←─命中，秒传成功────────────│                              │
  │                              │                              │
  或未命中：                      │                              │
  │──直接上传(file+bucket)────→│──PutObject─────────────────→│
  │←─fileKey──────────────────│←─OK─────────────────────────│
```

### 6.2 大文件分片上传流程（代理模式）

```
调用方                          文件服务                        MinIO
  │──秒传检查(md5)────────────→│                              │
  │←─未命中────────────────────│                              │
  │──初始化分片上传(proxy)────→│──CreateMultipartUpload──────→│
  │←─uploadId+分片信息────────│←─UploadID───────────────────│
  │──上传分片1─────────────────→│──UploadPart(1)─────────────→│
  │←─etag1────────────────────│←─ETag1──────────────────────│
  │──上传分片2─────────────────→│──UploadPart(2)─────────────→│
  │←─etag2────────────────────│←─ETag2──────────────────────│
  │  ...                         │                              │
  │──完成上传──────────────────→│──CompleteMultipartUpload───→│
  │←─fileKey──────────────────│←─OK─────────────────────────│
  │                              │──异步回调(如有)────────────→│调用方
```

### 6.3 大文件分片上传流程（预签名模式）

```
调用方                          文件服务                        MinIO
  │──秒传检查(md5)────────────→│                              │
  │←─未命中────────────────────│                              │
  │──初始化分片上传(presign)──→│──CreateMultipartUpload──────→│
  │                              │──GeneratePresignedUrls─────→│
  │←─uploadId+预签名URL列表───│                              │
  │──直传分片1到MinIO────────────────────────────────────────→│
  │←─ETag1───────────────────────────────────────────────────│
  │──通知part1完成(etag1)─────→│──更新chunk──────────────────→│
  │──直传分片2到MinIO────────────────────────────────────────→│
  │←─ETag2───────────────────────────────────────────────────│
  │──通知part2完成(etag2)─────→│──更新chunk──────────────────→│
  │  ...                                                         │
  │──通知partN完成(etagN)────→│──检测全部完成！              │
  │                              │──自动CompleteMultipart────→│
  │←─{autoCompleted:true,      │←─OK─────────────────────────│
  │    fileKey}───────────────│──异步回调(如有)────────────→│调用方
  │                              │                              │
  │  [兜底] 若未收到自动完成响应：                               │
  │──显式调完成接口────────────→│──幂等返回fileKey────────────│
```

### 6.4 断点续传流程

```
调用方                          文件服务
  │──查询上传进度(uploadId)───→│──查询已上传分片──────────────→
  │←─已上传[1,3,5]────────────│
  │──跳过1,3,5，续传2,4,6───→│
```

### 6.5 秒传流程

```
调用方                          文件Service                    MySQL
  │──秒传检查(md5+bucket+path)→│──findByHashAndBucketAndPath→│
  │                              │←─命中───────────────────────│
  │←─{instant:true, fileKey}───│                              │
```

---

## 7. 配置设计

### 7.1 application.yml

```yaml
server:
  port: 8080

spring:
  datasource:
    url: ${MYSQL_URL:jdbc:mysql://172.16.209.11:3306/file_storage?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai}
    username: ${MYSQL_USERNAME:root}
    password: ${MYSQL_PASSWORD:123456}
    driver-class-name: com.mysql.cj.jdbc.Driver
mybatis-plus:
  mapper-locations: classpath*:/mapper/**/*.xml
  configuration:
    map-underscore-to-camel-case: true
    log-impl: org.apache.ibatis.logging.slf4j.Slf4jImpl
  global-config:
    db-config:
      id-type: auto
flyway:
  enabled: true
  locations: classpath:db/migration
  baseline-on-migrate: true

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

所有敏感配置使用 `${ENV_VAR:default}` 格式，支持环境变量覆盖。

---

## 8. 日志规范

### 8.1 日志拦截器

通过 `HandlerInterceptor` 拦截所有 API 请求，记录：

- 请求方法 + URL
- 请求参数（Query + Body，文件内容除外）
- 响应状态码 + 响应体
- 请求耗时

日志格式示例：
```
[INFO ] 2026-05-08 10:00:00.123 [http-nio-8080-exec-1] c.s.i.LoggingInterceptor - >>> POST /api/v1/upload/init, params: {fileName=test.mp4, fileSize=104857600, uploadMode=proxy}
[INFO ] 2026-05-08 10:00:00.456 [http-nio-8080-exec-1] c.s.i.LoggingInterceptor - <<< POST /api/v1/upload/init, status: 200, cost: 333ms, response: {code=0, data={uploadId=xxx, chunkCount=20}}
```

### 8.2 日志级别规范

| 级别 | 使用场景 |
|------|---------|
| ERROR | 影响程序运行的异常、S3 操作失败、数据库异常 |
| WARN | 业务异常（文件不存在、上传已过期等）、回调失败 |
| INFO | 接口出入参、关键业务操作（秒传命中、分片合并完成等） |
| DEBUG | S3 请求细节、SQL 参数等调试信息 |

### 8.3 关键业务日志点

- 秒传命中/未命中
- 分片上传成功/失败
- 分片合并完成
- 回调通知发送成功/失败
- 过期上传清理
- 文件删除

---

## 9. 并发安全设计

### 9.1 秒传竞态

场景：两个请求同时上传相同 MD5 的文件到同一 bucket 同一目录。

解决方案：
- 秒传查询条件为 `fileMd5 + bucket + path` 且 `status=1`（已完成），同一目录下同一 MD5 只保留一条已完成记录
- `unique_key` 条件唯一索引（仅 status=1 时生效）保证幂等，同时允许同一文件并发上传（status=0 时 unique_key 为 NULL，不冲突）
- 初始化上传前再次检查（双重检查），若发现已存在 status=1 的记录则转为秒传

### 9.2 分片重复上传

场景：网络超时导致调用方重试同一分片。

解决方案：
- `(file_id, part_number)` 唯一索引
- 若分片已上传，直接返回已记录的 ETag（幂等）

### 9.3 自动完成并发竞态

场景：预签名模式下，最后两个分片几乎同时上传完成，两个 `part-complete` 请求同时检测到"所有分片已上传"，同时触发 `CompleteMultipartUpload`。

解决方案：
- 使用乐观锁：更新 `file` 状态时加条件 `UPDATE file SET status = 1 WHERE id = ? AND status = 0`，只有一行受影响（即只有一个线程成功）
- 成功的线程执行 `CompleteMultipartUpload` 合并
- **若 S3 合并失败，必须回滚**：`UPDATE file SET status = 0 WHERE id = ?`，将状态恢复为上传中，允许重试
- 失败的线程说明文件已被其他线程完成，直接返回结果（幂等）
- S3 `CompleteMultipartUpload` 本身对同一 UploadID 只能调用一次，重复调用会返回错误，需捕获并按已完成处理

---

## 10. 过期清理

通过 `@Scheduled` 定时任务（每小时执行一次）：

1. 查询 `status=0` 且 `created_at < NOW() - INTERVAL expire_hours HOUR` 的记录
2. 通过 `file` 表的 `upload_id` 调用 S3 `AbortMultipartUpload` 清理未完成的分片
3. 删除关联的 `chunk` 记录
4. 删除 `file` 记录

---

## 11. 回调通知

上传完成后，若 `file` 记录中 `callback_url` 非空：

1. 异步发送 HTTP POST 请求到 `callback_url`
2. 请求体包含 `fileKey`、`fileName`、`fileSize`、`bucket`、`path`、`status`
3. 失败时重试最多 3 次（指数退避）
4. 回调结果记录日志（成功/失败）

---

## 12. 错误码定义

| 错误码 | 说明 |
|--------|------|
| 0 | 成功 |
| 10001 | 文件不存在 |
| 10002 | 文件已存在（秒传命中不算错误） |
| 10003 | 上传任务不存在 |
| 10004 | 分片序号不合法 |
| 10005 | 分片未全部上传完成 |
| 10006 | 上传已过期或已完成 |
| 10008 | 文件上传中，不允许删除 |
| 20001 | S3 操作失败 |
| 20002 | 数据库操作失败 |
| 20003 | 回调通知失败 |

---

## 13. Docker 镜像构建

### 13.1 Dockerfile（ARM64）

文件：`Dockerfile.arm64`

```dockerfile
FROM eclipse-temurin:8u432-b06-jre-mysqlclient-noble-arm64

LABEL maintainer="storage-service"

WORKDIR /app

COPY target/file-storage-service-1.0.0.jar app.jar

ENV MYSQL_URL=jdbc:mysql://localhost:3306/file_storage?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai \
    MYSQL_USERNAME=root \
    MYSQL_PASSWORD=123456 \
    S3_ENDPOINT=http://localhost:9000 \
    S3_ACCESS_KEY=minioadmin \
    S3_SECRET_KEY=minioadmin \
    S3_REGION=us-east-1 \
    S3_PRESIGN_UPLOAD_EXPIRATION=3600000 \
    S3_PRESIGN_DOWNLOAD_EXPIRATION=3600000 \
    FILE_DEFAULT_CHUNK_SIZE=5242880 \
    FILE_MAX_FILE_SIZE=5368709120 \
    FILE_UPLOAD_EXPIRE_HOURS=24 \
    FILE_CALLBACK_ENABLED=true \
    FILE_CALLBACK_RETRY_TIMES=3 \
    SERVER_PORT=8080 \
    JAVA_OPTS="-Xms256m -Xmx512m"

EXPOSE ${SERVER_PORT}

ENTRYPOINT ["sh", "-c", "java ${JAVA_OPTS} -jar app.jar"]
```

### 13.2 Dockerfile（AMD64）

文件：`Dockerfile.amd64`

```dockerfile
FROM eclipse-temurin:8u432-b06-jre-mysqlclient-noble-amd64

LABEL maintainer="storage-service"

WORKDIR /app

COPY target/file-storage-service-1.0.0.jar app.jar

ENV MYSQL_URL=jdbc:mysql://localhost:3306/file_storage?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=Asia/Shanghai \
    MYSQL_USERNAME=root \
    MYSQL_PASSWORD=123456 \
    S3_ENDPOINT=http://localhost:9000 \
    S3_ACCESS_KEY=minioadmin \
    S3_SECRET_KEY=minioadmin \
    S3_REGION=us-east-1 \
    S3_PRESIGN_UPLOAD_EXPIRATION=3600000 \
    S3_PRESIGN_DOWNLOAD_EXPIRATION=3600000 \
    FILE_DEFAULT_CHUNK_SIZE=5242880 \
    FILE_MAX_FILE_SIZE=5368709120 \
    FILE_UPLOAD_EXPIRE_HOURS=24 \
    FILE_CALLBACK_ENABLED=true \
    FILE_CALLBACK_RETRY_TIMES=3 \
    SERVER_PORT=8080 \
    JAVA_OPTS="-Xms256m -Xmx512m"

EXPOSE ${SERVER_PORT}

ENTRYPOINT ["sh", "-c", "java ${JAVA_OPTS} -jar app.jar"]
```

### 13.3 环境变量说明

| 环境变量 | 默认值 | 说明 |
|----------|--------|------|
| MYSQL_URL | jdbc:mysql://localhost:3306/file_storage?... | MySQL 连接地址 |
| MYSQL_USERNAME | root | MySQL 用户名 |
| MYSQL_PASSWORD | 123456 | MySQL 密码 |
| S3_ENDPOINT | http://localhost:9000 | MinIO/S3 端点 |
| S3_ACCESS_KEY | minioadmin | S3 Access Key |
| S3_SECRET_KEY | minioadmin | S3 Secret Key |
| S3_REGION | us-east-1 | S3 Region |
| S3_PRESIGN_UPLOAD_EXPIRATION | 3600000 | 预签名上传 URL 有效期（毫秒） |
| S3_PRESIGN_DOWNLOAD_EXPIRATION | 3600000 | 预签名下载 URL 有效期（毫秒） |
| FILE_DEFAULT_CHUNK_SIZE | 5242880 | 默认分片大小（5MB） |
| FILE_MAX_FILE_SIZE | 5368709120 | 最大文件大小（5GB） |
| FILE_UPLOAD_EXPIRE_HOURS | 24 | 上传任务过期时间（小时） |
| FILE_CALLBACK_ENABLED | true | 是否启用回调通知 |
| FILE_CALLBACK_RETRY_TIMES | 3 | 回调重试次数 |
| SERVER_PORT | 8080 | 服务端口 |
| JAVA_OPTS | -Xms256m -Xmx512m | JVM 参数 |

### 13.4 打包脚本

文件：`scripts/build.sh`

```bash
#!/bin/bash

# 文件存储服务多架构 Docker 镜像打包脚本
# 用法:
#   ./scripts/build.sh              # 构建 ARM64 + AMD64 双架构镜像
#   ./scripts/build.sh arm64        # 仅构建 ARM64 镜像
#   ./scripts/build.sh amd64        # 仅构建 AMD64 镜像

set -e

IMAGE_NAME="file-storage-service"
IMAGE_TAG="1.0.0"
PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"

echo "========================================="
echo " 文件存储服务 Docker 镜像构建"
echo " 项目目录: ${PROJECT_DIR}"
echo " 镜像名称: ${IMAGE_NAME}:${IMAGE_TAG}"
echo "========================================="

# Maven 打包
echo ""
echo "[1/3] Maven 打包..."
cd "${PROJECT_DIR}"
mvn clean package -DskipTests -q
echo "Maven 打包完成"

# 构建指定架构的镜像
build_image() {
    local arch=$1
    local dockerfile="Dockerfile.${arch}"

    if [ ! -f "${PROJECT_DIR}/${dockerfile}" ]; then
        echo "错误: ${dockerfile} 不存在"
        exit 1
    fi

    echo ""
    echo "[2/3] 构建 ${arch} 镜像..."
    docker build -f "${PROJECT_DIR}/${dockerfile}" \
        -t "${IMAGE_NAME}:${IMAGE_TAG}-${arch}" \
        "${PROJECT_DIR}"
    echo "${arch} 镜像构建完成: ${IMAGE_NAME}:${IMAGE_TAG}-${arch}"
}

# 推送镜像（可选）
push_image() {
    local arch=$1
    echo ""
    echo "[3/4] 推送 ${arch} 镜像..."
    docker push "${IMAGE_NAME}:${IMAGE_TAG}-${arch}" 2>/dev/null || \
        echo "推送失败或未配置仓库，跳过推送"
}

# 导出镜像为 tar.gz
save_image() {
    local arch=$1
    local output_dir="${PROJECT_DIR}/dist"
    mkdir -p "${output_dir}"
    local output_file="${output_dir}/${IMAGE_NAME}-${IMAGE_TAG}-${arch}.tar.gz"

    echo ""
    echo "[4/4] 导出 ${arch} 镜像为 tar.gz..."
    docker save "${IMAGE_NAME}:${IMAGE_TAG}-${arch}" | gzip > "${output_file}"
    echo "${arch} 镜像已导出: ${output_file}"
    echo "文件大小: $(du -h "${output_file}" | cut -f1)"
}

# 主流程
ARCH="${1:-all}"

if [ "${ARCH}" = "arm64" ] || [ "${ARCH}" = "all" ]; then
    build_image "arm64"
    push_image "arm64"
    save_image "arm64"
fi

if [ "${ARCH}" = "amd64" ] || [ "${ARCH}" = "all" ]; then
    build_image "amd64"
    push_image "amd64"
    save_image "amd64"
fi

echo ""
echo "========================================="
echo " 构建完成"
echo "========================================="
if [ "${ARCH}" = "all" ]; then
    echo " ARM64:  ${IMAGE_NAME}:${IMAGE_TAG}-arm64"
    echo " AMD64:  ${IMAGE_NAME}:${IMAGE_TAG}-amd64"
else
    echo " ${ARCH^^}: ${IMAGE_NAME}:${IMAGE_TAG}-${ARCH}"
fi
echo ""
echo " 导出文件位于: ${PROJECT_DIR}/dist/"
echo "========================================="
