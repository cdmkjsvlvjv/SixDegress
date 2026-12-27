package com.sixdegrees.sdk.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.Instant;

@Getter
@AllArgsConstructor
public class UserInfoResponse {

    private final Long id;
    private final Long userId;
    private final String userName;
    private final Integer userGender;
    private final String userSignature;
    private final String userProfile;
    private final BigDecimal money;
    private final Instant createTime;
    private final Instant updateTime;
}
