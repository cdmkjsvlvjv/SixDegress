package com.sixdegrees.sdk.request;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

public class PersonRequest {

    @NotBlank(message = "name 不能为空")
    @Size(max = 100, message = "name 长度不能超过 100")
    private String name;

    @Size(max = 500, message = "bio 长度不能超过 500")
    private String bio;

    public PersonRequest() {
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getBio() {
        return bio;
    }

    public void setBio(String bio) {
        this.bio = bio;
    }
}
