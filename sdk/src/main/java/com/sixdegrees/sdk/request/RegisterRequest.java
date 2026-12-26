package com.sixdegrees.sdk.request;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

public class RegisterRequest {

    @NotBlank(message = "username 不能为空")
    @Pattern(
            regexp = "^[A-Za-z0-9_]{3,50}$",
            message = "username 只能包含字母、数字、下划线，长度 3-50"
    )
    private String username;

    @NotBlank(message = "password 不能为空")
    @Size(min = 8, max = 72, message = "password 长度需为 8-72 个字符")
    private String password;

    public RegisterRequest() {
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
