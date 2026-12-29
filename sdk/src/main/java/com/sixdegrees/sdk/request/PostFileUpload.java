package com.sixdegrees.sdk.request;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.io.InputStream;

/**
 * 上传并关联到帖子的文件。InputStream 由调用方负责关闭。
 */
@Getter
@AllArgsConstructor
public class PostFileUpload {

    private final String fileName;

    private final InputStream content;
}
