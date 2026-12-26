package com.sixdegrees.sdk.dto;

import java.time.Instant;

public class PersonDto {

    private final Long id;
    private final String name;
    private final String bio;
    private final Instant createdAt;

    public PersonDto(Long id, String name, String bio, Instant createdAt) {
        this.id = id;
        this.name = name;
        this.bio = bio;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getBio() {
        return bio;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
