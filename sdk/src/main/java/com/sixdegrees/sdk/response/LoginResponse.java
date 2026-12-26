package com.sixdegrees.sdk.response;

import com.sixdegrees.sdk.dto.AppUserDto;

import java.time.Instant;

public class LoginResponse {

    private final String token;
    private final String tokenType;
    private final long expiresIn;
    private final Instant expiresAt;
    private final AppUserDto user;

    public LoginResponse(
            String token,
            String tokenType,
            long expiresIn,
            Instant expiresAt,
            AppUserDto user
    ) {
        this.token = token;
        this.tokenType = tokenType;
        this.expiresIn = expiresIn;
        this.expiresAt = expiresAt;
        this.user = user;
    }

    public String getToken() {
        return token;
    }

    public String getTokenType() {
        return tokenType;
    }

    public long getExpiresIn() {
        return expiresIn;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public AppUserDto getUser() {
        return user;
    }
}
