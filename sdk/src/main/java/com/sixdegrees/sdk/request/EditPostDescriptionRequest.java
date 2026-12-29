package com.sixdegrees.sdk.request;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Positive;
import javax.validation.constraints.Size;

@Data
public class EditPostDescriptionRequest {

    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须大于 0")
    private Long postId;

    @NotNull(message = "description 不能为空")
    @Size(max = 512, message = "description 长度不能超过 512")
    private String description;
}
