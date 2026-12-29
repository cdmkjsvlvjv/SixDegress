package com.sixdegrees.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.sixdegrees.entity.PostFile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PostFileMapper extends BaseMapper<PostFile> {

    @Select("SELECT COALESCE(MAX(file_order), 0) FROM tb_post_file WHERE post_id = #{postId}")
    Integer selectMaxFileOrder(@Param("postId") Long postId);
}
