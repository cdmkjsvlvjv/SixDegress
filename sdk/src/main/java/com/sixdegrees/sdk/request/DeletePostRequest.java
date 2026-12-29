package com.sixdegrees.sdk.request;

import lombok.Data;

import javax.validation.constraints.NotNull;
import javax.validation.constraints.Positive;

@Data
public class DeletePostRequest {

    @NotNull(message = "postId 不能为空")
    @Positive(message = "postId 必须大于 0")
    private Long postId;
}
