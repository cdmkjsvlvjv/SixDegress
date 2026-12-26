package com.sixdegrees.sdk.dto;

import java.time.Instant;

public class AppUserDto {

    private final Long id;
    private final String username;
    private final String role;
    private final boolean enabled;
    private final Instant createdAt;

    public AppUserDto(Long id, String username, String role, boolean enabled, Instant createdAt) {
        this.id = id;
        this.username = username;
        this.role = role;
        this.enabled = enabled;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getRole() {
        return role;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
