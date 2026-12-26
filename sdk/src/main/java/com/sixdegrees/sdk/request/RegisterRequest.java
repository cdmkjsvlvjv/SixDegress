package com.sixdegrees.sdk.request;

import lombok.Data;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

@Data
public class RegisterRequest {

    @NotBlank(message = "userId 不能为空")
    @Size(max = 32, message = "userId 长度不能超过 32")
    private String userId;

    @NotBlank(message = "password 不能为空")
    @Size(min = 8, max = 72, message = "password 长度需为 8-72 个字符")
    private String password;
}
