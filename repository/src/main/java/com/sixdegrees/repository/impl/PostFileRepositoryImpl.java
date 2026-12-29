package com.sixdegrees.repository.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.entity.PostFile;
import com.sixdegrees.mapper.PostFileMapper;
import com.sixdegrees.repository.PostFileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PostFileRepositoryImpl implements PostFileRepository {

    private final PostFileMapper postFileMapper;

    @Override
    public int findMaxFileOrder(Long postId) {
        Integer max = postFileMapper.selectMaxFileOrder(postId);
        return max == null ? 0 : max;
    }

    @Override
    public boolean exists(Long postId, Long fileId) {
        Long count = postFileMapper.selectCount(
                Wrappers.<PostFile>lambdaQuery()
                        .eq(PostFile::getPostId, postId)
                        .eq(PostFile::getFileId, fileId)
        );
        return count != null && count > 0;
    }

    @Override
    public void insert(PostFile postFile) {
        postFileMapper.insert(postFile);
    }
}
