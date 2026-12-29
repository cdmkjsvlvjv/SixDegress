package com.sixdegrees.entity;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 当前用户已上传完成的文件查询投影，不是数据库表实体。
 */
@Data
@NoArgsConstructor
public class OwnedFileView {

    private Long fileId;
    private String fileName;
    private Long fileSize;
    private Instant createTime;
}
