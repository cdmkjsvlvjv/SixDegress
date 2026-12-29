package com.sixdegrees.repository;

import com.sixdegrees.entity.PostInfo;

import java.time.Instant;

public interface PostInfoRepository {

    void insert(PostInfo postInfo);

    PostInfo findActiveById(Long postId);

    PostInfo findActiveByIdForUpdate(Long postId);

    int updateDescription(Long postId, Long posterId, String description, Instant updateTime);

    int logicalDelete(Long postId, Long posterId, Instant updateTime);
}
