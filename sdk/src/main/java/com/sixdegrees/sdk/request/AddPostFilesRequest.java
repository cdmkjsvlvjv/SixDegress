package com.sixdegrees.sdk.request;

import lombok.Data;

import javax.validation.constraints.NotEmpty;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Positive;
import javax.validation.constraints.Size;
import java.util.List;

@Data
public class AddPostFilesRequest {

    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须大于 0")
    private Long postId;

    @NotEmpty(message = "fileIds 不能为空")
    @Size(max = 50, message = "一次最多选择 50 个文件")
    private List<Long> fileIds;
}
