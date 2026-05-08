package com.storage.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分片实体
 * <p>
 * 对应数据库 chunk 表，记录分片上传的元数据信息。
 * 通过 file_id 逻辑关联 file 表（不使用物理外键）。
 * </p>
 *
 * <h3>状态说明：</h3>
 * <ul>
 *   <li>0-待上传：分片尚未上传</li>
 *   <li>1-已上传：分片已上传到 S3</li>
 *   <li>2-已合并：分片已合并到完整文件（当前版本未使用）</li>
 * </ul>
 *
 * <h3>幂等设计：</h3>
 * <p>(file_id, part_number) 唯一索引保证分片不重复。
 * 若分片已上传，直接返回已记录的 ETag。</p>
 */
@Data
@TableName("chunk")
public class ChunkEntity {

    /** 主键 ID */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** S3 Multipart Upload ID */
    private String uploadId;

    /** 关联文件 ID（逻辑外键） */
    private Long fileId;

    /** 分片序号（从 1 开始） */
    private Integer partNumber;

    /** 分片大小（字节） */
    private Long chunkSize;

    /** 分片 MD5（可选，用于完整性校验） */
    private String chunkMd5;

    /** S3 返回的 ETag */
    private String etag;

    /** 分片状态（0-待上传 1-已上传 2-已合并） */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 更新时间 */
    private LocalDateTime updatedAt;
}
