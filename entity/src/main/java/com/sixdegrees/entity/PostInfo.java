package com.sixdegrees.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@NoArgsConstructor
@TableName("tb_post_info")
public class PostInfo {

    public static final int DELETED = 0;
    public static final int ACTIVE = 1;

    @TableId(value = "post_id", type = IdType.AUTO)
    private Long postId;

    /**
     * 发帖人ID，关联 tb_user_login.id
     */
    private Long posterId;

    /**
     * 帖子描述
     */
    private String description;

    /**
     * 0 = deleted, 1 = not deleted.
     */
    private Integer deleted;

    private Instant createTime;
    private Instant updateTime;
}
