package com.sixdegrees.sdk.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

@Getter
@AllArgsConstructor
public class UserLoginDto {

    private final Long id;
    private final String userId;
    private final Integer deleted;
    private final Instant createTime;
    private final Instant updateTime;
}
