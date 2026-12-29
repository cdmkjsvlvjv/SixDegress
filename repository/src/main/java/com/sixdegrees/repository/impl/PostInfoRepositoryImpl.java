package com.sixdegrees.repository.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.entity.PostInfo;
import com.sixdegrees.mapper.PostInfoMapper;
import com.sixdegrees.repository.PostInfoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;

@Repository
@RequiredArgsConstructor
public class PostInfoRepositoryImpl implements PostInfoRepository {

    private final PostInfoMapper postInfoMapper;

    @Override
    public void insert(PostInfo postInfo) {
        postInfoMapper.insert(postInfo);
    }

    @Override
    public PostInfo findActiveById(Long postId) {
        return postInfoMapper.selectOne(
                Wrappers.<PostInfo>lambdaQuery()
                        .eq(PostInfo::getPostId, postId)
                        .eq(PostInfo::getDeleted, PostInfo.ACTIVE)
        );
    }

    @Override
    public PostInfo findActiveByIdForUpdate(Long postId) {
        return postInfoMapper.selectOne(
                Wrappers.<PostInfo>lambdaQuery()
                        .eq(PostInfo::getPostId, postId)
                        .eq(PostInfo::getDeleted, PostInfo.ACTIVE)
                        .last("FOR UPDATE")
        );
    }

    @Override
    public int updateDescription(
            Long postId,
            Long posterId,
            String description,
            Instant updateTime
    ) {
        return postInfoMapper.update(
                null,
                Wrappers.<PostInfo>lambdaUpdate()
                        .set(PostInfo::getDescription, description)
                        .set(PostInfo::getUpdateTime, updateTime)
                        .eq(PostInfo::getPostId, postId)
                        .eq(PostInfo::getPosterId, posterId)
                        .eq(PostInfo::getDeleted, PostInfo.ACTIVE)
        );
    }

    @Override
    public int logicalDelete(Long postId, Long posterId, Instant updateTime) {
        return postInfoMapper.update(
                null,
                Wrappers.<PostInfo>lambdaUpdate()
                        .set(PostInfo::getDeleted, PostInfo.DELETED)
                        .set(PostInfo::getUpdateTime, updateTime)
                        .eq(PostInfo::getPostId, postId)
                        .eq(PostInfo::getPosterId, posterId)
                        .eq(PostInfo::getDeleted, PostInfo.ACTIVE)
        );
    }
}
