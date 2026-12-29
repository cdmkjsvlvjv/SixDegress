package com.sixdegrees.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@NoArgsConstructor
@TableName("tb_post_file")
public class PostFile {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 帖子ID，关联 tb_post_info.post_id
     */
    private Long postId;

    /**
     * 文件ID，关联 tb_file_basic.file_id
     */
    private Long fileId;

    /**
     * 文件在帖子内的顺序，从 1 开始
     */
    private Integer fileOrder;

    private Instant createTime;
    private Instant updateTime;
}
