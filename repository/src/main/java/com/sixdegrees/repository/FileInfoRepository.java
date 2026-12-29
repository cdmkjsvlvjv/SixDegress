package com.sixdegrees.repository;

import com.sixdegrees.entity.FileInfo;
import com.sixdegrees.entity.OwnedFileView;

import java.util.List;

public interface FileInfoRepository {

    FileInfo findByFileId(Long fileId);

    List<OwnedFileView> listOwnedCompletedFiles(
            Long ownerId,
            String keyword,
            int limit,
            long offset
    );

    void insert(FileInfo fileInfo);
}
