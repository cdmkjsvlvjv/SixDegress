package com.sixdegrees.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@NoArgsConstructor
@TableName("tb_file_info")
public class FileInfo {

    public static final int PERMISSION_PUBLIC = 0;

    @TableId(value = "info_id", type = IdType.AUTO)
    private Long infoId;

    /**
     * 文件ID，关联 tb_file_basic.file_id
     */
    private Long fileId;

    private String fileName;

    private String description;

    private Long fileView;

    private Long fileDownload;

    /**
     * 文件所有者，关联 tb_user_login.id
     */
    private Long ownerId;

    private Integer permission;

    private BigDecimal filePrice;

    private Instant createTime;
    private Instant updateTime;
}
