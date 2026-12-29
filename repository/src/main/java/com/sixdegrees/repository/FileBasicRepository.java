package com.sixdegrees.repository;

import com.sixdegrees.entity.FileBasic;

public interface FileBasicRepository {

    FileBasic findByFileId(Long fileId);

    FileBasic findByHash(String fileHash);

    void insert(FileBasic fileBasic);
}
