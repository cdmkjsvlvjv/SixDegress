package com.sixdegrees.repository.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.time.Instant;

/**
 * Example domain entity. Replace or extend it with the real Six Degrees model.
 */
@TableName("persons")
public class Person {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String name;
    private String bio;
    private Instant createdAt;

    public Person() {
    }

    public Person(String name, String bio) {
        this.name = name;
        this.bio = bio;
        this.createdAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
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

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
