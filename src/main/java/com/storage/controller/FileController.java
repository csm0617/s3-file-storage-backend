package com.storage.controller;

import com.storage.common.Result;
import com.storage.dto.request.FileQueryRequest;
import com.storage.dto.request.InstantCheckRequest;
import com.storage.dto.response.FileDetailResponse;
import com.storage.dto.response.FileDownloadUrlResponse;
import com.storage.dto.response.InstantCheckResponse;
import com.storage.service.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import javax.servlet.http.HttpServletRequest;
import javax.validation.Valid;
import java.util.Map;

/**
 * 文件管理 Controller
 * <p>
 * 提供文件上传、下载、秒传检查、删除、列表查询、目录浏览等接口。
 * 所有业务逻辑委托给 FileService 处理。
 * </p>
 */
@RestController
@RequestMapping("/api/v1/file")
@Tag(name = "文件管理")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;

    /** 秒传检查：根据 fileMd5 + bucket + path 查询是否已存在相同内容的已完成文件 */
    @PostMapping("/instant")
    @Operation(summary = "秒传检查", description = "根据 fileMd5 + bucket + path 查询是否已存在相同内容的已完成文件，命中则秒传")
    public Result<InstantCheckResponse> instantCheck(@Valid @RequestBody InstantCheckRequest request) {
        return Result.success(fileService.instantCheck(request));
    }

    /** 小文件直接上传：先秒传检查，不命中则 PutObject 上传 */
    @PostMapping("/upload")
    @Operation(summary = "文件上传", description = "小文件直接上传（< 100MB），先秒传检查，不命中则上传到 S3")
    public Result<Map<String, Object>> upload(@Parameter(description = "上传的文件") @RequestParam("file") MultipartFile file,
                                              @Parameter(description = "S3 存储桶名称") @RequestParam("bucket") String bucket,
                                              @Parameter(description = "文件目录路径") @RequestParam(value = "path", required = false) String path,
                                              @Parameter(description = "文件 MD5 哈希值") @RequestParam("fileMd5") String fileMd5,
                                              @Parameter(description = "上传完成回调 URL") @RequestParam(value = "callbackUrl", required = false) String callbackUrl) {
        return Result.success(fileService.upload(file, bucket, path, fileMd5, callbackUrl));
    }

    /** 文件下载：支持 Range 断点下载，中文文件名 */
    @GetMapping(value = "/download/{fileKey}", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @Operation(summary = "文件下载", description = "代理流式下载，支持 Range 参数实现断点下载，中文文件名。range 格式如：0-1023 或 1048576-，为空则下载全部")
    public ResponseEntity<Resource> download(
            @Parameter(description = "文件唯一标识") @PathVariable String fileKey,
            @Parameter(description = "下载范围，如 0-1023 或 1048576-，为空则下载全部") @RequestParam(value = "range", required = false) String range) {
        return fileService.download(fileKey, range);
    }

    /** 获取预签名下载 URL */
    @GetMapping("/download-url/{fileKey}")
    @Operation(summary = "获取文件下载 URL", description = "生成预签名下载 URL，客户端直连 MinIO 下载")
    public Result<FileDownloadUrlResponse> getDownloadUrl(@Parameter(description = "文件唯一标识") @PathVariable String fileKey) {
        return Result.success(fileService.getDownloadUrl(fileKey));
    }

    /** 删除文件：status=0 拒绝，S3 删除幂等 */
    @DeleteMapping("/{fileKey}")
    @Operation(summary = "删除文件", description = "删除文件元数据和 S3 对象，上传中的文件不允许删除")
    public Result<Void> delete(@Parameter(description = "文件唯一标识") @PathVariable String fileKey) {
        fileService.delete(fileKey);
        return Result.success();
    }

    /** 文件列表查询：分页，支持按桶、目录、类型、状态筛选 */
    @GetMapping("/list")
    @Operation(summary = "文件列表", description = "分页查询文件列表，支持按桶、目录、类型、状态筛选")
    public Result<Map<String, Object>> list(FileQueryRequest request) {
        return Result.success(fileService.list(request));
    }

    /** 查询文件详情 */
    @GetMapping("/{fileKey}")
    @Operation(summary = "文件详情", description = "查询文件详细信息")
    public Result<FileDetailResponse> detail(@Parameter(description = "文件唯一标识") @PathVariable String fileKey) {
        return Result.success(fileService.detail(fileKey));
    }

    /** 目录浏览：查询指定桶和路径下的子目录列表 */
    @GetMapping("/directories")
    @Operation(summary = "目录列表", description = "浏览指定桶和路径下的子目录列表")
    public Result<Map<String, Object>> directories(@Parameter(description = "S3 存储桶名称") @RequestParam("bucket") String bucket,
                                                    @Parameter(description = "文件目录路径") @RequestParam(value = "path", required = false) String path) {
        return Result.success(fileService.directories(bucket, path));
    }
}
