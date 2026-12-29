package com.sixdegrees.sdk.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class PostFileResponse {

    private final Long fileId;
    private final String fileName;
    private final Integer fileOrder;
    private final Long fileSize;
}
