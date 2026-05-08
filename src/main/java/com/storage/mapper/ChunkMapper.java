package com.storage.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.storage.entity.ChunkEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 分片 Mapper
 * <p>
 * 继承 MyBatis Plus BaseMapper，提供 chunk 表的基础 CRUD 操作。
 * 包含自定义 SQL 用于乐观锁状态更新和分片统计查询。
 * </p>
 */
@Mapper
public interface ChunkMapper extends BaseMapper<ChunkEntity> {

    /**
     * 查询已上传的分片序号列表
     *
     * @param fileId 文件 ID
     * @return 已上传的分片序号列表（升序）
     */
    @Select("SELECT part_number FROM chunk WHERE file_id = #{fileId} AND status = 1 ORDER BY part_number")
    List<Integer> selectUploadedPartNumbers(@Param("fileId") Long fileId);

    /**
     * 统计已上传分片数量
     *
     * @param fileId 文件 ID
     * @return 已上传分片数量
     */
    @Select("SELECT COUNT(*) FROM chunk WHERE file_id = #{fileId} AND status = 1")
    int countUploadedParts(@Param("fileId") Long fileId);

    /**
     * 乐观锁：将文件状态从上传中更新为已完成
     * <p>只有 status=0 时才能更新成功，保证只有一个线程能获得执行权。</p>
     *
     * @param id 文件 ID
     * @return 受影响行数（1-成功，0-已被其他线程更新）
     */
    @Update("UPDATE file SET status = 1 WHERE id = #{id} AND status = 0")
    int updateStatusToCompleted(@Param("id") Long id);

    /**
     * 回滚：将文件状态从已完成恢复为上传中
     * <p>S3 合并失败时调用，允许重试。</p>
     *
     * @param id 文件 ID
     * @return 受影响行数
     */
    @Update("UPDATE file SET status = 0 WHERE id = #{id} AND status = 1")
    int updateStatusToUploading(@Param("id") Long id);
}
