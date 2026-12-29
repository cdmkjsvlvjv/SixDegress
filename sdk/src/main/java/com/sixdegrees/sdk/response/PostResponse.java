package com.sixdegrees.sdk.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

@Getter
@AllArgsConstructor
public class PostResponse {

    private final Long postId;
    private final Long posterId;
    private final String description;
    private final Instant createTime;
    private final Instant updateTime;
}
