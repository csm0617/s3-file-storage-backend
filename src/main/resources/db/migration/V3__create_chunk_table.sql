CREATE TABLE IF NOT EXISTS `chunk` (
    `id` BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    `upload_id` VARCHAR(128) NOT NULL COMMENT 'S3分片上传ID',
    `file_id` BIGINT NOT NULL COMMENT '关联file表ID',
    `part_number` INT NOT NULL COMMENT '分片序号（从1开始）',
    `chunk_size` BIGINT NOT NULL DEFAULT 0 COMMENT '分片大小（字节）',
    `chunk_md5` VARCHAR(32) NOT NULL DEFAULT '' COMMENT '分片MD5哈希值（可选，用于完整性校验）',
    `etag` VARCHAR(128) NOT NULL DEFAULT '' COMMENT 'S3返回的ETag（分片上传标识）',
    `status` TINYINT NOT NULL DEFAULT 0 COMMENT '分片状态：0-待上传 1-已上传 2-已合并',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    UNIQUE KEY `uk_file_part` (`file_id`, `part_number`),
    KEY `idx_upload_id` (`upload_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文件分片记录表';
