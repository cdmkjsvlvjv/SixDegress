package com.sixdegrees.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sixdegrees.entity.FileInfo;
import com.sixdegrees.entity.OwnedFileView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface FileInfoMapper extends BaseMapper<FileInfo> {

    @Select("SELECT i.file_id, i.file_name, b.file_size, b.create_time "
            + "FROM tb_file_info i "
            + "JOIN tb_file_basic b ON b.file_id = i.file_id "
            + "WHERE i.owner_id = #{ownerId} "
            + "AND b.file_status = 1 AND b.deleted = 1 "
            + "ORDER BY b.create_time DESC, i.file_id DESC "
            + "LIMIT #{limit} OFFSET #{offset}")
    List<OwnedFileView> selectOwnedCompletedFiles(
            @Param("ownerId") Long ownerId,
            @Param("limit") int limit,
            @Param("offset") long offset
    );

    @Select("SELECT i.file_id, i.file_name, b.file_size, b.create_time "
            + "FROM tb_file_info i "
            + "JOIN tb_file_basic b ON b.file_id = i.file_id "
            + "WHERE i.owner_id = #{ownerId} "
            + "AND b.file_status = 1 AND b.deleted = 1 "
            + "AND LOCATE(LOWER(#{keyword}), LOWER(i.file_name)) > 0 "
            + "ORDER BY b.create_time DESC, i.file_id DESC "
            + "LIMIT #{limit} OFFSET #{offset}")
    List<OwnedFileView> selectOwnedCompletedFilesByKeyword(
            @Param("ownerId") Long ownerId,
            @Param("keyword") String keyword,
            @Param("limit") int limit,
            @Param("offset") long offset
    );
}
