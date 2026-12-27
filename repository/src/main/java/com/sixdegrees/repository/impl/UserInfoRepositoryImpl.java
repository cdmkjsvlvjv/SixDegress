package com.sixdegrees.repository.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.entity.UserInfo;
import com.sixdegrees.entity.enums.UserGender;
import com.sixdegrees.mapper.UserInfoMapper;
import com.sixdegrees.repository.UserInfoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;

@Repository
@RequiredArgsConstructor
public class UserInfoRepositoryImpl implements UserInfoRepository {

    private final UserInfoMapper userInfoMapper;

    @Override
    public UserInfo findByUserId(Long userId) {
        return userInfoMapper.selectOne(
                Wrappers.<UserInfo>lambdaQuery().eq(UserInfo::getUserId, userId)
        );
    }

    @Override
    public void insert(UserInfo userInfo) {
        userInfoMapper.insert(userInfo);
    }

    @Override
    public int updateTextInfo(
            Long id,
            String userName,
            UserGender userGender,
            String userSignature,
            Instant updateTime
    ) {
        return userInfoMapper.update(
                null,
                Wrappers.<UserInfo>lambdaUpdate()
                        .set(UserInfo::getUserName, userName)
                        .set(UserInfo::getUserGender, userGender)
                        .set(UserInfo::getUserSignature, userSignature)
                        .set(UserInfo::getUpdateTime, updateTime)
                        .eq(UserInfo::getId, id)
        );
    }

    @Override
    public int updateProfile(Long id, String userProfile, Instant updateTime) {
        return userInfoMapper.update(
                null,
                Wrappers.<UserInfo>lambdaUpdate()
                        .set(UserInfo::getUserProfile, userProfile)
                        .set(UserInfo::getUpdateTime, updateTime)
                        .eq(UserInfo::getId, id)
        );
    }
}
