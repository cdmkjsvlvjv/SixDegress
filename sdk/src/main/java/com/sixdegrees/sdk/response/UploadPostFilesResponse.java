package com.sixdegrees.sdk.response;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

@Getter
@AllArgsConstructor
public class UploadPostFilesResponse {

    private final Long postId;
    private final List<PostFileResponse> files;
}
