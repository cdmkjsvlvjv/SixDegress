package com.sixdegrees.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@NoArgsConstructor
@TableName("tb_file_basic")
public class FileBasic {

    public static final int STATUS_UPLOADING = 0;
    public static final int STATUS_COMPLETED = 1;
    public static final int STATUS_FAILED = 2;

    public static final int DELETED = 0;
    public static final int ACTIVE = 1;

    @TableId(value = "file_id", type = IdType.AUTO)
    private Long fileId;

    /**
     * 相对文件存储根目录的路径，不对外返回
     */
    private String fileUrl;

    private Integer fileStatus;

    private Long fileSize;

    private String fileHash;

    private Integer deleted;

    private Instant createTime;
    private Instant updateTime;
}
