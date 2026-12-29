package com.sixdegrees.repository.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.entity.FileInfo;
import com.sixdegrees.entity.OwnedFileView;
import com.sixdegrees.mapper.FileInfoMapper;
import com.sixdegrees.repository.FileInfoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class FileInfoRepositoryImpl implements FileInfoRepository {

    private final FileInfoMapper fileInfoMapper;

    @Override
    public FileInfo findByFileId(Long fileId) {
        return fileInfoMapper.selectOne(
                Wrappers.<FileInfo>lambdaQuery()
                        .eq(FileInfo::getFileId, fileId)
        );
    }

    @Override
    public List<OwnedFileView> listOwnedCompletedFiles(
            Long ownerId,
            String keyword,
            int limit,
            long offset
    ) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return fileInfoMapper.selectOwnedCompletedFiles(ownerId, limit, offset);
        }
        return fileInfoMapper.selectOwnedCompletedFilesByKeyword(
                ownerId,
                keyword,
                limit,
                offset
        );
    }

    @Override
    public void insert(FileInfo fileInfo) {
        fileInfoMapper.insert(fileInfo);
    }
}
