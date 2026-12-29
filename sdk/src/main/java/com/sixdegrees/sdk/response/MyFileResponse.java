package com.sixdegrees.sdk.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

@Getter
@AllArgsConstructor
public class MyFileResponse {

    private final Long fileId;
    private final String fileName;
    private final Long fileSize;
    private final Instant createTime;
}
