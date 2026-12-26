package com.sixdegrees.sdk.response;

import com.sixdegrees.sdk.dto.UserLoginDto;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

@Getter
@AllArgsConstructor
public class LoginResponse {

    private final String token;
    private final String tokenType;
    private final long expiresIn;
    private final Instant expiresAt;
    private final UserLoginDto user;
}
