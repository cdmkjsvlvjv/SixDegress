package com.sixdegrees.sdk.request;

import lombok.Data;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.NotNull;
import javax.validation.constraints.Size;

@Data
public class UserInfoRequest {

    @NotBlank(message = "userName 不能为空")
    @Size(max = 32, message = "userName 长度不能超过 32")
    private String userName;

    @NotNull(message = "userGender 不能为空")
    @Min(value = 0, message = "userGender 只能是 0、1 或 2")
    @Max(value = 2, message = "userGender 只能是 0、1 或 2")
    private Integer userGender;

    @Size(max = 128, message = "userSignature 长度不能超过 128")
    private String userSignature;
}
