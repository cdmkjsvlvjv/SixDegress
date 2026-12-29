package com.sixdegrees.repository;

import com.sixdegrees.entity.PostFile;

public interface PostFileRepository {

    int findMaxFileOrder(Long postId);

    boolean exists(Long postId, Long fileId);

    void insert(PostFile postFile);
}
