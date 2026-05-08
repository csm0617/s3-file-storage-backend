# 文件存储服务使用文档

## 1. 服务概述

本服务是基于 MinIO 的文件存储服务，提供完整的文件生命周期管理能力。

**核心能力：**

- 小文件上传（直传）
- 大文件分片上传（代理模式 / 预签名模式）
- 断点续传
- 秒传（基于 MD5 去重）
- 文件下载（代理下载 / 预签名 URL 下载）
- 文件删除
- 文件列表查询与详情查看
- 目录浏览
- Bucket 管理

**统一响应格式：**

```json
{
  "code": 0,
  "message": "成功",
  "data": { ... }
}
```

---

## 2. 快速开始

### 2.1 环境要求

- Java 8+
- MySQL 5.7+
- MinIO

### 2.2 配置说明

通过以下环境变量进行配置：

| 环境变量 | 说明 | 示例 |
|----------|------|------|
| `MYSQL_URL` | MySQL 连接地址 | `jdbc:mysql://localhost:3306/storage` |
| `MYSQL_USERNAME` | MySQL 用户名 | `root` |
| `MYSQL_PASSWORD` | MySQL 密码 | `123456` |
| `S3_ENDPOINT` | MinIO 端点地址 | `http://localhost:9000` |
| `S3_ACCESS_KEY` | MinIO Access Key | `minioadmin` |
| `S3_SECRET_KEY` | MinIO Secret Key | `minioadmin` |
| `S3_REGION` | MinIO 区域 | `us-east-1` |

### 2.3 启动命令

```bash
mvn spring-boot:run
```

### 2.4 Swagger UI

服务启动后，访问 [http://localhost:8080/swagger-ui.html](http://localhost:8080/swagger-ui.html) 查看在线 API 文档。

---

## 3. API 调用示例

### 3.1 秒传检查

上传文件前，先通过 MD5 检查文件是否已存在，避免重复上传。

**请求：**

```bash
curl -X POST http://localhost:8080/api/v1/file/instant \
  -H "Content-Type: application/json" \
  -d '{
    "fileMd5": "d41d8cd98f00b204e9800998ecf8427e",
    "fileName": "example.txt",
    "fileSize": 1024,
    "bucket": "my-bucket",
    "path": "docs"
  }'
```

**命中响应（文件已存在，可直接使用）：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "instant": true,
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
  }
}
```

**未命中响应（文件不存在，需上传）：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "instant": false,
    "fileKey": null
  }
}
```

---

### 3.2 小文件上传

适用于小文件（建议 5MB 以下）直接上传，使用 `multipart/form-data` 格式。

**请求：**

```bash
curl -X POST http://localhost:8080/api/v1/file/upload \
  -F "file=@/path/to/example.txt" \
  -F "bucket=my-bucket" \
  -F "path=docs" \
  -F "fileMd5=d41d8cd98f00b204e9800998ecf8427e"
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `file` | File | 是 | 上传的文件 |
| `bucket` | String | 是 | 目标 Bucket 名称 |
| `path` | String | 否 | 文件存储路径 |
| `fileMd5` | String | 是 | 文件 MD5 值 |
| `callbackUrl` | String | 否 | 上传完成后的回调通知地址 |

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "fileName": "example.txt",
    "fileSize": 1024,
    "bucket": "my-bucket",
    "path": "docs"
  }
}
```

---

### 3.3 大文件分片上传（代理模式）

代理模式下，所有分片数据经由服务端转发至 MinIO，适用于调用方无法直连 MinIO 的场景。

**完整流程：初始化 → 循环上传分片 → 完成上传**

#### 步骤一：初始化上传

```bash
curl -X POST http://localhost:8080/api/v1/upload/init \
  -H "Content-Type: application/json" \
  -d '{
    "fileName": "large-video.mp4",
    "fileSize": 104857600,
    "fileMd5": "abc123def456abc123def456abc123de",
    "contentType": "video/mp4",
    "bucket": "my-bucket",
    "path": "videos",
    "chunkSize": 5242880,
    "uploadMode": "proxy"
  }'
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `fileName` | String | 是 | 文件名 |
| `fileSize` | Long | 是 | 文件大小（字节） |
| `fileMd5` | String | 是 | 文件 MD5 值 |
| `contentType` | String | 否 | 文件 MIME 类型 |
| `bucket` | String | 是 | 目标 Bucket |
| `path` | String | 否 | 存储路径 |
| `chunkSize` | Long | 否 | 分片大小（字节），默认 5MB |
| `uploadMode` | String | 是 | 上传模式，此处填 `proxy` |
| `callbackUrl` | String | 否 | 上传完成后的回调地址 |

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "uploadId": "upload-uuid-xxxx",
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "chunkCount": 20,
    "chunkSize": 5242880,
    "presignedUrls": null
  }
}
```

#### 步骤二：循环上传分片

对每个分片调用此接口，`partNumber` 从 1 开始。

```bash
curl -X POST http://localhost:8080/api/v1/upload/chunk \
  -F "uploadId=upload-uuid-xxxx" \
  -F "partNumber=1" \
  -F "file=@/path/to/chunk_1.bin"
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `uploadId` | String | 是 | 初始化返回的上传 ID |
| `partNumber` | int | 是 | 分片序号，从 1 开始 |
| `file` | File | 是 | 分片文件数据 |

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "partNumber": 1,
    "etag": "\"abc123etag\""
  }
}
```

#### 步骤三：完成上传

所有分片上传完毕后，调用完成接口合并分片。

```bash
curl -X POST "http://localhost:8080/api/v1/upload/complete?uploadId=upload-uuid-xxxx"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
  }
}
```

---

### 3.4 大文件分片上传（预签名模式）

预签名模式下，客户端直接将分片数据上传至 MinIO，服务端仅负责元数据管理，适合大文件高并发场景。

**完整流程：初始化 → 直传 MinIO → part-complete 通知 → 自动完成/兜底完成**

#### 步骤一：初始化上传

```bash
curl -X POST http://localhost:8080/api/v1/upload/init \
  -H "Content-Type: application/json" \
  -d '{
    "fileName": "large-video.mp4",
    "fileSize": 104857600,
    "fileMd5": "abc123def456abc123def456abc123de",
    "contentType": "video/mp4",
    "bucket": "my-bucket",
    "path": "videos",
    "chunkSize": 5242880,
    "uploadMode": "presign"
  }'
```

**响应（包含预签名 URL 列表）：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "uploadId": "upload-uuid-xxxx",
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "chunkCount": 20,
    "chunkSize": 5242880,
    "presignedUrls": [
      {
        "partNumber": 1,
        "uploadUrl": "http://localhost:9000/my-bucket/videos/xxx?X-Amz-Algorithm=...&partNumber=1"
      },
      {
        "partNumber": 2,
        "uploadUrl": "http://localhost:9000/my-bucket/videos/xxx?X-Amz-Algorithm=...&partNumber=2"
      }
    ]
  }
}
```

#### 步骤二：直传 MinIO

使用预签名 URL 将分片直接上传至 MinIO，无需经过服务端：

```bash
curl -X PUT "http://localhost:9000/my-bucket/videos/xxx?X-Amz-Algorithm=...&partNumber=1" \
  -H "Content-Type: video/mp4" \
  --data-binary @/path/to/chunk_1.bin
```

> 注意：响应头中的 `ETag` 值需要记录，用于后续 part-complete 通知。

#### 步骤三：part-complete 通知

每个分片直传 MinIO 成功后，通知服务端该分片已上传完成。当所有分片都完成时，服务端会自动合并（`autoCompleted=true`）。

```bash
curl -X POST http://localhost:8080/api/v1/upload/presign/part-complete \
  -H "Content-Type: application/json" \
  -d '{
    "uploadId": "upload-uuid-xxxx",
    "partNumber": 1,
    "etag": "\"abc123etag\"",
    "chunkMd5": "d41d8cd98f00b204e9800998ecf8427e"
  }'
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `uploadId` | String | 是 | 上传 ID |
| `partNumber` | Integer | 是 | 分片序号 |
| `etag` | String | 是 | MinIO 返回的 ETag |
| `chunkMd5` | String | 否 | 分片 MD5 值 |

**响应（自动完成）：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "autoCompleted": true,
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
  }
}
```

**响应（未自动完成，还有分片未上传）：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "autoCompleted": false,
    "fileKey": null
  }
}
```

#### 步骤四（兜底）：手动完成上传

如果因并发等原因导致自动完成未触发，可手动调用完成接口：

```bash
curl -X POST "http://localhost:8080/api/v1/upload/presign/complete?uploadId=upload-uuid-xxxx"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
  }
}
```

---

### 3.5 断点续传

上传中断后，可查询上传进度，跳过已上传的分片继续上传。

#### 查询上传进度

```bash
curl -X GET "http://localhost:8080/api/v1/upload/progress?uploadId=upload-uuid-xxxx"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "uploadId": "upload-uuid-xxxx",
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "chunkCount": 20,
    "uploadedParts": [1, 2, 3, 5, 6],
    "status": "uploading"
  }
}
```

#### 续传操作

根据 `uploadedParts` 跳过已上传的分片（如上例中 1、2、3、5、6 已上传），仅上传缺失的分片（4、7-20），然后调用完成接口即可。

---

### 3.6 预签名 URL 刷新

预签名 URL 有时效限制，过期后需刷新获取新的上传地址。

#### 刷新所有分片的 URL

```bash
curl -X POST http://localhost:8080/api/v1/upload/presign/refresh \
  -H "Content-Type: application/json" \
  -d '{
    "uploadId": "upload-uuid-xxxx"
  }'
```

#### 刷新指定分片的 URL

```bash
curl -X POST http://localhost:8080/api/v1/upload/presign/refresh \
  -H "Content-Type: application/json" \
  -d '{
    "uploadId": "upload-uuid-xxxx",
    "partNumbers": [7, 8, 9]
  }'
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `uploadId` | String | 是 | 上传 ID |
| `partNumbers` | List\<Integer\> | 否 | 需要刷新的分片序号列表，为空则刷新所有 |

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "presignedUrls": [
      {
        "partNumber": 7,
        "uploadUrl": "http://localhost:9000/my-bucket/...?X-Amz-Algorithm=...&partNumber=7"
      },
      {
        "partNumber": 8,
        "uploadUrl": "http://localhost:9000/my-bucket/...?X-Amz-Algorithm=...&partNumber=8"
      },
      {
        "partNumber": 9,
        "uploadUrl": "http://localhost:9000/my-bucket/...?X-Amz-Algorithm=...&partNumber=9"
      }
    ]
  }
}
```

---

### 3.7 文件下载

#### 代理下载

通过服务端代理下载文件，支持 `Range` 头实现断点下载。

```bash
curl -X GET "http://localhost:8080/api/v1/file/download/a1b2c3d4-e5f6-7890-abcd-ef1234567890" \
  -o downloaded-file.txt
```

**断点下载（指定 Range）：**

```bash
curl -X GET "http://localhost:8080/api/v1/file/download/a1b2c3d4-e5f6-7890-abcd-ef1234567890" \
  -H "Range: bytes=0-1048575" \
  -o part1.bin
```

#### 预签名下载

获取文件的预签名下载 URL，客户端直接从 MinIO 下载，减轻服务端压力。

```bash
curl -X GET "http://localhost:8080/api/v1/file/download-url/a1b2c3d4-e5f6-7890-abcd-ef1234567890"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "downloadUrl": "http://localhost:9000/my-bucket/docs/xxx?X-Amz-Algorithm=...",
    "expiresIn": 3600
  }
}
```

> `expiresIn` 为链接有效时长（秒），过期后需重新获取。

---

### 3.8 文件删除

```bash
curl -X DELETE "http://localhost:8080/api/v1/file/a1b2c3d4-e5f6-7890-abcd-ef1234567890"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": null
}
```

> 注意：文件上传中（status=0）时不允许删除，需先取消上传任务。

---

### 3.9 文件列表查询

```bash
curl -X GET "http://localhost:8080/api/v1/file/list?bucket=my-bucket&page=1&size=20"
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `page` | Integer | 否 | 页码，默认 1 |
| `size` | Integer | 否 | 每页条数，默认 20 |
| `bucket` | String | 否 | 按 Bucket 过滤 |
| `path` | String | 否 | 按路径过滤 |
| `contentType` | String | 否 | 按文件类型过滤 |
| `status` | Integer | 否 | 按状态过滤（0-上传中，1-已完成） |

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "records": [
      {
        "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
        "fileName": "example.txt",
        "fileSize": 1024,
        "fileMd5": "d41d8cd98f00b204e9800998ecf8427e",
        "contentType": "text/plain",
        "bucket": "my-bucket",
        "path": "docs",
        "status": 1,
        "createdAt": "2025-01-01T10:00:00",
        "updatedAt": "2025-01-01T10:00:00"
      }
    ],
    "total": 100,
    "page": 1,
    "size": 20
  }
}
```

---

### 3.10 文件详情

```bash
curl -X GET "http://localhost:8080/api/v1/file/a1b2c3d4-e5f6-7890-abcd-ef1234567890"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "fileKey": "a1b2c3d4-e5f6-7890-abcd-ef1234567890",
    "fileName": "example.txt",
    "fileSize": 1024,
    "fileMd5": "d41d8cd98f00b204e9800998ecf8427e",
    "contentType": "text/plain",
    "bucket": "my-bucket",
    "path": "docs",
    "status": 1,
    "createdAt": "2025-01-01T10:00:00",
    "updatedAt": "2025-01-01T10:00:00"
  }
}
```

---

### 3.11 目录浏览

```bash
curl -X GET "http://localhost:8080/api/v1/file/directories?bucket=my-bucket&path=docs"
```

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| `bucket` | String | 是 | Bucket 名称 |
| `path` | String | 否 | 目录路径，为空则浏览根目录 |

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "directories": ["docs/reports", "docs/images"]
  }
}
```

---

### 3.12 Bucket 管理

#### 创建 Bucket

```bash
curl -X POST http://localhost:8080/api/v1/bucket \
  -H "Content-Type: application/json" \
  -d '{
    "bucketName": "my-bucket"
  }'
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "bucketName": "my-bucket",
    "created": true
  }
}
```

> `created` 为 `false` 表示 Bucket 已存在，未重复创建。

#### 检查 Bucket 是否存在

```bash
curl -X GET "http://localhost:8080/api/v1/bucket/my-bucket"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "bucketName": "my-bucket",
    "exists": true
  }
}
```

#### 列出所有 Bucket

```bash
curl -X GET "http://localhost:8080/api/v1/bucket/list"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": {
    "buckets": [
      {
        "name": "my-bucket",
        "createdAt": "2025-01-01T10:00:00"
      },
      {
        "name": "another-bucket",
        "createdAt": "2025-01-02T14:30:00"
      }
    ]
  }
}
```

---

### 3.13 取消上传

取消进行中的上传任务，清理已上传的分片数据。

```bash
curl -X DELETE "http://localhost:8080/api/v1/upload/cancel?uploadId=upload-uuid-xxxx"
```

**响应：**

```json
{
  "code": 0,
  "message": "成功",
  "data": null
}
```

---

## 4. 错误码参考

| 错误码 | 说明 |
|--------|------|
| 0 | 成功 |
| 10001 | 文件不存在 |
| 10002 | 文件已存在 |
| 10003 | 上传任务不存在 |
| 10004 | 分片序号不合法 |
| 10005 | 分片未全部上传完成 |
| 10006 | 上传已过期或已完成 |
| 10008 | 文件上传中，不允许此操作 |
| 20001 | S3 操作失败 |
| 20002 | 数据库操作失败 |
| 20003 | 回调通知失败 |

**错误响应示例：**

```json
{
  "code": 10001,
  "message": "文件不存在",
  "data": null
}
```

---

## 5. 上传模式选择指南

| 对比项 | 代理模式 | 预签名模式 |
|--------|----------|------------|
| 数据流向 | 客户端 → 服务端 → MinIO | 客户端 → MinIO（直连） |
| 服务端压力 | 高（需转发所有分片数据） | 低（仅管理元数据） |
| 网络要求 | 客户端只需访问服务端 | 客户端需能直连 MinIO |
| 适用场景 | 内网环境、MinIO 不对外暴露 | 大文件高并发、MinIO 可直连 |
| 实现复杂度 | 简单 | 需处理预签名 URL 刷新和 part-complete 通知 |

**建议：**

- 如果调用方**无法直连 MinIO**（如浏览器跨域限制、网络隔离等），选择**代理模式**
- 如果调用方**可以直连 MinIO**，且追求**更高性能和更低服务端负载**，选择**预签名模式**
- 预签名模式下，注意预签名 URL 的有效期，过期前及时调用刷新接口
