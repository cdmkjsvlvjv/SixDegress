package com.sixdegrees.sdk.request;

import lombok.Data;

import javax.validation.constraints.Size;

@Data
public class CreatePostRequest {

    @Size(max = 512, message = "description 长度不能超过 512")
    private String description;
}
