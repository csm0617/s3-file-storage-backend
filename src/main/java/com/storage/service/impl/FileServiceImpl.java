package com.storage.service.impl;

import com.amazonaws.services.s3.model.AmazonS3Exception;
import com.amazonaws.services.s3.model.S3Object;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.storage.common.BusinessException;
import com.storage.common.ErrorCode;
import com.storage.config.S3Config;
import com.storage.dto.request.FileQueryRequest;
import com.storage.dto.request.InstantCheckRequest;
import com.storage.dto.response.FileDetailResponse;
import com.storage.dto.response.FileDownloadUrlResponse;
import com.storage.dto.response.InstantCheckResponse;
import com.storage.entity.ChunkEntity;
import com.storage.entity.FileEntity;
import com.storage.mapper.ChunkMapper;
import com.storage.mapper.FileMapper;
import com.storage.service.FileService;
import com.storage.service.S3ObjectService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 文件服务实现
 * <p>
 * 提供小文件上传、下载、删除、秒传检查、文件列表查询、目录浏览等功能。
 * 所有 S3 操作通过 S3ObjectService 接口调用，不直接依赖 AmazonS3 SDK。
 * </p>
 *
 * <h3>核心设计：</h3>
 * <ul>
 *   <li>秒传：基于 fileMd5 + bucket + path + status=1 联合查询去重</li>
 *   <li>下载：支持 Range 头断点下载，S3 NoSuchKey 异常记录数据不一致告警</li>
 *   <li>删除：status=0 的文件拒绝删除，S3 删除为幂等操作</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileServiceImpl implements FileService {

    private final FileMapper fileMapper;
    private final ChunkMapper chunkMapper;
    private final S3ObjectService s3ObjectService;
    private final S3Config s3Config;

    /**
     * 秒传检查
     * <p>根据 fileMd5 + bucket + path 且 status=1 联合查询，命中则直接返回已有文件的 fileKey。</p>
     */
    @Override
    public InstantCheckResponse instantCheck(InstantCheckRequest request) {
        FileEntity file = findCompletedFile(request.getFileMd5(), request.getBucket(), request.getPath());
        if (file != null) {
            log.info("秒传命中, fileMd5={}, bucket={}, path={}", request.getFileMd5(), request.getBucket(), request.getPath());
            return InstantCheckResponse.hit(file.getFileKey());
        }
        return InstantCheckResponse.miss();
    }

    /**
     * 小文件直接上传
     * <p>
     * 流程：秒传检查 → ensureBucket → 生成 fileKey/objectKey → S3 PutObject → 写入 file 记录
     * </p>
     */
    @Override
    public Map<String, Object> upload(MultipartFile file, String bucket, String path, String fileMd5, String callbackUrl) {
        /* 秒传检查：同一 bucket 同一目录下相同 MD5 且已完成的文件视为重复 */
        FileEntity existing = findCompletedFile(fileMd5, bucket, path);
        if (existing != null) {
            log.info("小文件上传秒传命中, fileMd5={}, bucket={}, path={}", fileMd5, bucket, path);
            Map<String, Object> result = new HashMap<>();
            result.put("fileKey", existing.getFileKey());
            result.put("fileName", existing.getFileName());
            result.put("fileSize", existing.getFileSize());
            result.put("bucket", existing.getBucket());
            result.put("path", existing.getPath());
            return result;
        }

        /* 确保 Bucket 存在 */
        ensureBucketExists(bucket);

        /* 生成文件唯一标识和 S3 对象键 */
        String fileKey = UUID.randomUUID().toString();
        String ext = getExtension(file.getOriginalFilename());
        String objectKey = StringUtils.hasText(path) ? path + "/" + fileKey + ext : fileKey + ext;

        /* 调用 S3 PutObject 上传文件 */
        try {
            s3ObjectService.putObject(bucket, objectKey, file.getInputStream(), file.getSize(), file.getContentType());
        } catch (IOException e) {
            log.error("小文件上传失败, bucket={}, objectKey={}", bucket, objectKey, e);
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        /* 写入 file 记录，状态=已完成 */
        FileEntity entity = new FileEntity();
        entity.setFileKey(fileKey);
        entity.setFileName(file.getOriginalFilename());
        entity.setFileMd5(fileMd5);
        entity.setFileSize(file.getSize());
        entity.setContentType(file.getContentType());
        entity.setBucket(bucket);
        entity.setPath(path);
        entity.setObjectKey(objectKey);
        entity.setStatus(1);
        entity.setCallbackUrl(callbackUrl);
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        fileMapper.insert(entity);

        Map<String, Object> result = new HashMap<>();
        result.put("fileKey", fileKey);
        result.put("fileName", entity.getFileName());
        result.put("fileSize", entity.getFileSize());
        result.put("bucket", bucket);
        result.put("path", path);
        return result;
    }

    /**
     * 文件下载（代理流式下载）
     * <p>
     * 支持断点下载和中文文件名：
     * - range 为空：流式从 S3 读取全部内容返回，HTTP 200
     * - range 非空（如 "0-1023" 或 "1048576-"）：构造 S3 Range 请求，返回 206 Partial Content
     * - 中文文件名使用 RFC 5987 编码（filename*=UTF-8''xxx），兼容所有主流浏览器
     * </p>
     * <p>
     * 若 S3 返回 NoSuchKey（对象被外部删除等），返回错误码 20001 并记录数据不一致告警日志。
     * </p>
     */
    @Override
    public ResponseEntity<Resource> download(String fileKey, String range) {
        /* 校验文件 status=1（已完成），上传中的文件拒绝下载 */
        FileEntity file = getAndValidateCompleted(fileKey);

        /* 解析并校验 range 参数，不合法则抛出异常 */
        long[] rangeParts = null;
        String s3RangeHeader = null;
        if (StringUtils.hasText(range)) {
            rangeParts = parseAndValidateRange(range, file.getFileSize());
            s3RangeHeader = "bytes=" + rangeParts[0] + "-" + rangeParts[1];
        }

        /* 根据 range 参数决定是否断点下载 */
        S3Object s3Object;
        try {
            if (s3RangeHeader != null) {
                s3Object = s3ObjectService.getObject(file.getBucket(), file.getObjectKey(), s3RangeHeader);
            } else {
                s3Object = s3ObjectService.getObject(file.getBucket(), file.getObjectKey());
            }
        } catch (AmazonS3Exception e) {
            if ("NoSuchKey".equals(e.getErrorCode())) {
                log.error("S3 数据不一致，fileKey={}, objectKey={}", fileKey, file.getObjectKey(), e);
                throw new BusinessException(ErrorCode.S3_ERROR);
            }
            throw new BusinessException(ErrorCode.S3_ERROR);
        }

        /* 构建响应头，支持中文文件名（RFC 5987） */
        String encodedFileName = URLEncoder.encode(file.getFileName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        String contentDisposition = "attachment; filename=\"" + encodedFileName
                + "\"; filename*=UTF-8''" + encodedFileName;

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_DISPOSITION, contentDisposition);
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        headers.setContentType(MediaType.parseMediaType(
                file.getContentType() != null ? file.getContentType() : "application/octet-stream"));

        InputStreamResource resource = new InputStreamResource(s3Object.getObjectContent());

        if (rangeParts != null) {
            /* Range 请求：返回 206 Partial Content */
            long contentLength = s3Object.getObjectMetadata().getContentLength();
            headers.set(HttpHeaders.CONTENT_RANGE, "bytes " + rangeParts[0] + "-"
                    + (rangeParts[0] + contentLength - 1) + "/" + file.getFileSize());
            headers.setContentLength(contentLength);
            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .headers(headers)
                    .body(resource);
        }

        /* 完整下载：返回 200 OK */
        headers.setContentLength(s3Object.getObjectMetadata().getContentLength());
        return ResponseEntity.ok()
                .headers(headers)
                .body(resource);
    }

    /**
     * 获取预签名下载 URL
     * <p>校验文件 status=1 后，生成预签名下载 URL。</p>
     */
    @Override
    public FileDownloadUrlResponse getDownloadUrl(String fileKey) {
        /* 校验文件 status=1（已完成），上传中的文件拒绝生成下载 URL */
        FileEntity file = getAndValidateCompleted(fileKey);
        long expiration = s3Config.getPresign().getDownloadExpiration();
        Date expireDate = new Date(System.currentTimeMillis() + expiration);
        String url = s3ObjectService.generatePresignedDownloadUrl(file.getBucket(), file.getObjectKey(), expireDate);
        return new FileDownloadUrlResponse(url, expiration / 1000);
    }

    /**
     * 删除文件
     * <p>
     * 流程：
     * 1. 若文件 status=0（上传中），拒绝删除，返回错误码 10008
     * 2. 调用 S3 DeleteObject 删除对象（幂等，对象不存在也返回成功）
     * 3. 删除关联的 chunk 记录
     * 4. 删除 file 记录
     * </p>
     */
    @Override
    public void delete(String fileKey) {
        FileEntity file = findByFileKey(fileKey);

        /* status=0 的文件拒绝删除 */
        if (file.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FILE_UPLOADING);
        }

        /* S3 删除对象（幂等操作） */
        s3ObjectService.deleteObject(file.getBucket(), file.getObjectKey());

        /* 删除关联的 chunk 记录和 file 记录 */
        chunkMapper.delete(new LambdaQueryWrapper<ChunkEntity>().eq(ChunkEntity::getFileId, file.getId()));
        fileMapper.deleteById(file.getId());
        log.info("文件删除完成, fileKey={}", fileKey);
    }

    /**
     * 文件列表查询
     * <p>支持按桶、目录、MIME 类型、状态筛选，分页返回。</p>
     */
    @Override
    public Map<String, Object> list(FileQueryRequest request) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(request.getBucket())) {
            wrapper.eq(FileEntity::getBucket, request.getBucket());
        }
        if (StringUtils.hasText(request.getPath())) {
            wrapper.likeRight(FileEntity::getPath, request.getPath());
        }
        if (StringUtils.hasText(request.getContentType())) {
            wrapper.like(FileEntity::getContentType, request.getContentType());
        }
        if (request.getStatus() != null) {
            wrapper.eq(FileEntity::getStatus, request.getStatus());
        }
        wrapper.orderByDesc(FileEntity::getCreatedAt);

        IPage<FileEntity> page = fileMapper.selectPage(
                new Page<>(request.getPage(), request.getSize()), wrapper);

        List<Map<String, Object>> records = page.getRecords().stream().map(f -> {
            Map<String, Object> item = new HashMap<>();
            item.put("fileKey", f.getFileKey());
            item.put("fileName", f.getFileName());
            item.put("fileSize", f.getFileSize());
            item.put("contentType", f.getContentType());
            item.put("bucket", f.getBucket());
            item.put("path", f.getPath());
            item.put("status", f.getStatus());
            item.put("createdAt", f.getCreatedAt() != null ? f.getCreatedAt().toString() : null);
            return item;
        }).collect(Collectors.toList());

        Map<String, Object> result = new HashMap<>();
        result.put("total", page.getTotal());
        result.put("page", page.getCurrent());
        result.put("size", page.getSize());
        result.put("records", records);
        return result;
    }

    /**
     * 查询文件详情
     */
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
        resp.setCreatedAt(file.getCreatedAt() != null ? file.getCreatedAt().toString() : null);
        resp.setUpdatedAt(file.getUpdatedAt() != null ? file.getUpdatedAt().toString() : null);
        return resp;
    }

    /**
     * 目录浏览
     * <p>查询指定 bucket 和 path 前缀的已完成文件，提取下一级目录名称去重返回。</p>
     */
    @Override
    public Map<String, Object> directories(String bucket, String path) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getBucket, bucket);
        wrapper.eq(FileEntity::getStatus, 1);
        if (StringUtils.hasText(path)) {
            wrapper.likeRight(FileEntity::getPath, path);
        }

        List<FileEntity> files = fileMapper.selectList(wrapper);
        Set<String> dirSet = new LinkedHashSet<>();
        for (FileEntity f : files) {
            String p = f.getPath();
            if (p == null || p.isEmpty()) {
                continue;
            }
            String prefix = StringUtils.hasText(path) ? path : "";
            String remaining = p.startsWith(prefix) ? p.substring(prefix.length()) : p;
            if (remaining.startsWith("/")) {
                remaining = remaining.substring(1);
            }
            if (remaining.isEmpty()) {
                continue;
            }
            int slashIndex = remaining.indexOf('/');
            String dirName = slashIndex > 0 ? remaining.substring(0, slashIndex) : remaining;
            String dirPath = StringUtils.hasText(path) ? path + "/" + dirName : dirName;
            dirSet.add(dirPath);
        }

        List<Map<String, Object>> directories = dirSet.stream().map(d -> {
            Map<String, Object> item = new HashMap<>();
            int lastSlash = d.lastIndexOf('/');
            item.put("name", lastSlash >= 0 ? d.substring(lastSlash + 1) : d);
            item.put("path", d);
            return item;
        }).collect(Collectors.toList());

        Map<String, Object> result = new HashMap<>();
        result.put("directories", directories);
        return result;
    }

    /**
     * 校验文件已完成（status=1），上传中的文件拒绝操作
     *
     * @param fileKey 文件唯一标识
     * @return 文件实体
     * @throws BusinessException 文件上传中时抛出 ErrorCode.FILE_UPLOADING
     */
    @Override
    public FileEntity getAndValidateCompleted(String fileKey) {
        FileEntity file = findByFileKey(fileKey);
        if (file.getStatus() == 0) {
            throw new BusinessException(ErrorCode.FILE_UPLOADING);
        }
        return file;
    }

    /**
     * 查找已完成的文件（秒传查询条件：fileMd5 + bucket + path + status=1）
     * <p>秒传粒度为 MD5 + bucket + path，同一目录下相同内容的文件视为重复。</p>
     */
    @Override
    public FileEntity findCompletedFile(String fileMd5, String bucket, String path) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getFileMd5, fileMd5);
        wrapper.eq(FileEntity::getBucket, bucket);
        wrapper.eq(FileEntity::getPath, path);
        wrapper.eq(FileEntity::getStatus, 1);
        wrapper.last("LIMIT 1");
        return fileMapper.selectOne(wrapper);
    }

    /**
     * 根据 fileKey 查找文件实体
     *
     * @param fileKey 文件唯一标识
     * @return 文件实体
     * @throws BusinessException 文件不存在时抛出
     */
    @Override
    public FileEntity findByFileKey(String fileKey) {
        LambdaQueryWrapper<FileEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileEntity::getFileKey, fileKey);
        FileEntity file = fileMapper.selectOne(wrapper);
        if (file == null) {
            throw new BusinessException(ErrorCode.FILE_NOT_FOUND);
        }
        return file;
    }

    /**
     * 确保 Bucket 存在，不存在则自动创建
     * <p>委托给 S3ObjectService 实现。</p>
     */
    @Override
    public void ensureBucketExists(String bucket) {
        s3ObjectService.ensureBucketExists(bucket);
    }

    /**
     * 获取文件扩展名（含点号）
     * <p>如 "test.mp4" 返回 ".mp4"，无扩展名返回空字符串。</p>
     */
    @Override
    public String getExtension(String fileName) {
        if (!StringUtils.hasText(fileName)) {
            return "";
        }
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex < 0) {
            return "";
        }
        return fileName.substring(dotIndex);
    }

    /**
     * 解析 HTTP Range 头
     * <p>支持格式：bytes=0-1023、bytes=1048576-</p>
     *
     * @param rangeHeader HTTP Range 请求头
     * @param fileSize    文件总大小
     * @return [start, end] 数组，解析失败返回 null
     */
    /**
     * 解析并校验 Range 参数
     * <p>
     * 前端传入格式：起始偏移-结束偏移，如 "0-1023" 或 "1048576-"
     * 校验规则：
     * - 格式必须为 数字-数字 或 数字-
     * - 起始偏移不能为负数
     * - 起始偏移不能超过文件大小
     * - 结束偏移不能超过文件大小 - 1
     * - 起始偏移不能大于结束偏移
     * </p>
     *
     * @param range    前端传入的范围字符串，如 "0-1023"
     * @param fileSize 文件总大小（字节）
     * @return [start, end] 范围数组
     */
    private long[] parseAndValidateRange(String range, long fileSize) {
        if (!range.matches("\\d+-\\d*")) {
            throw new BusinessException(ErrorCode.INVALID_PARAM.getCode(), "Range 格式不合法，正确格式如：0-1023 或 1048576-");
        }

        String[] parts = range.split("-", 2);
        long start = Long.parseLong(parts[0]);
        long end = parts.length > 1 && !parts[1].isEmpty() ? Long.parseLong(parts[1]) : fileSize - 1;

        if (start < 0) {
            throw new BusinessException(ErrorCode.INVALID_PARAM.getCode(), "Range 起始偏移不能为负数");
        }
        if (start >= fileSize) {
            throw new BusinessException(ErrorCode.INVALID_PARAM.getCode(), "Range 起始偏移超过文件大小");
        }
        if (end >= fileSize) {
            end = fileSize - 1;
        }
        if (start > end) {
            throw new BusinessException(ErrorCode.INVALID_PARAM.getCode(), "Range 起始偏移不能大于结束偏移");
        }

        return new long[]{start, end};
    }
}
