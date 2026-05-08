package com.storage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.storage.entity.FileEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 文件 Mapper
 * <p>继承 MyBatis Plus BaseMapper，提供 file 表的基础 CRUD 操作。</p>
 */
@Mapper
public interface FileMapper extends BaseMapper<FileEntity> {
}
