package com.storage.controller;

import com.storage.common.Result;
import com.storage.service.S3ObjectService;
import com.amazonaws.services.s3.model.Bucket;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Bucket 管理 Controller
 * <p>
 * 提供 Bucket 的创建、检查是否存在、列表查询等管理接口。
 * 上传文件时若 Bucket 不存在会自动创建，以下 API 用于显式管理。
 * 所有 S3 操作通过 S3ObjectService 接口调用，不直接依赖 AmazonS3 SDK。
 * </p>
 */
@RestController
@RequestMapping("/api/v1/bucket")
@Tag(name = "Bucket 管理")
@RequiredArgsConstructor
public class BucketController {

    private final S3ObjectService s3ObjectService;

    /**
     * 创建 Bucket
     * <p>若 Bucket 已存在则返回 created: false，不存在则创建并返回 created: true。</p>
     */
    @PostMapping
    @Operation(summary = "创建 Bucket", description = "创建 Bucket，已存在则返回 created: false")
    public Result<Map<String, Object>> create(@RequestBody Map<String, String> body) {
        String bucketName = body.get("bucketName");
        boolean created = false;
        if (!s3ObjectService.bucketExists(bucketName)) {
            s3ObjectService.createBucket(bucketName);
            created = true;
        }
        Map<String, Object> data = new HashMap<>();
        data.put("bucketName", bucketName);
        data.put("created", created);
        return Result.success(data);
    }

    /**
     * 检查 Bucket 是否存在
     */
    @GetMapping("/{bucketName}")
    @Operation(summary = "检查 Bucket 是否存在", description = "检查指定名称的 Bucket 是否存在")
    public Result<Map<String, Object>> check(@Parameter(description = "Bucket 名称") @PathVariable String bucketName) {
        Map<String, Object> data = new HashMap<>();
        data.put("bucketName", bucketName);
        data.put("exists", s3ObjectService.bucketExists(bucketName));
        return Result.success(data);
    }

    /**
     * 列出所有 Bucket
     */
    @GetMapping("/list")
    @Operation(summary = "列出所有 Bucket", description = "列出所有 Bucket 及其创建时间")
    public Result<Map<String, Object>> list() {
        List<Bucket> buckets = s3ObjectService.listBuckets();
        List<Map<String, Object>> bucketList = buckets.stream().map(b -> {
            Map<String, Object> item = new HashMap<>();
            item.put("name", b.getName());
            item.put("createdAt", Instant.ofEpochMilli(b.getCreationDate().getTime())
                    .atZone(ZoneId.systemDefault()).toLocalDateTime().toString());
            return item;
        }).collect(Collectors.toList());
        Map<String, Object> data = new HashMap<>();
        data.put("buckets", bucketList);
        return Result.success(data);
    }
}
