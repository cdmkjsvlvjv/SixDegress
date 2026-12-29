package com.sixdegrees.repository.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.entity.FileBasic;
import com.sixdegrees.mapper.FileBasicMapper;
import com.sixdegrees.repository.FileBasicRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class FileBasicRepositoryImpl implements FileBasicRepository {

    private final FileBasicMapper fileBasicMapper;

    @Override
    public FileBasic findByFileId(Long fileId) {
        return fileBasicMapper.selectById(fileId);
    }

    @Override
    public FileBasic findByHash(String fileHash) {
        return fileBasicMapper.selectOne(
                Wrappers.<FileBasic>lambdaQuery()
                        .eq(FileBasic::getFileHash, fileHash)
        );
    }

    @Override
    public void insert(FileBasic fileBasic) {
        fileBasicMapper.insert(fileBasic);
    }
}
