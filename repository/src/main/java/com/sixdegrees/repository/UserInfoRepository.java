package com.sixdegrees.repository;

import com.sixdegrees.entity.UserInfo;
import com.sixdegrees.entity.enums.UserGender;

import java.time.Instant;

public interface UserInfoRepository {

    UserInfo findByUserId(Long userId);

    void insert(UserInfo userInfo);

    int updateTextInfo(
            Long id,
            String userName,
            UserGender userGender,
            String userSignature,
            Instant updateTime
    );

    int updateProfile(Long id, String userProfile, Instant updateTime);
}
