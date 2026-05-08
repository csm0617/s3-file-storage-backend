package com.storage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 文件实体
 * <p>
 * 对应数据库 file 表，记录文件的元数据信息。
 * 每条记录独立拥有一个 S3 对象，无引用关系。
 * </p>
 *
 * <h3>状态说明：</h3>
 * <ul>
 *   <li>0-上传中：文件正在分片上传，不允许下载和删除</li>
 *   <li>1-已完成：文件上传完成，可正常下载和删除</li>
 * </ul>
 *
 * <h3>秒传设计：</h3>
 * <p>秒传粒度为 MD5 + bucket + path，同一目录下相同内容的文件视为重复。
 * unique_key 条件唯一索引（仅 status=1 时生效）保证幂等。</p>
 */
@Data
@TableName("file")
public class FileEntity {

    /** 主键 ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 文件唯一标识（UUID） */
    private String fileKey;

    /** 原始文件名 */
    private String fileName;

    /** 文件内容 MD5（秒传依据，非唯一） */
    private String fileMd5;

    /** 文件大小（字节） */
    private Long fileSize;

    /** MIME 类型 */
    private String contentType;

    /** MinIO 桶名（上传时指定，用于项目/业务隔离） */
    private String bucket;

    /** 文件目录路径（如 images/2024，用于 Object Key 前缀） */
    private String path;

    /** MinIO 对象键（path 非空时：{path}/{uuid}.{ext}，path 为空时：{uuid}.{ext}） */
    private String objectKey;

    /** 文件状态（0-上传中 1-已完成） */
    private Integer status;

    /** S3 Multipart Upload ID（分片上传时使用） */
    private String uploadId;

    /** 上传完成回调 URL（可选） */
    private String callbackUrl;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 更新时间 */
    private LocalDateTime updatedAt;
}
