package com.sixdegrees.service;

import com.sixdegrees.entity.UserInfo;
import com.sixdegrees.entity.UserLogin;
import com.sixdegrees.entity.enums.UserGender;
import com.sixdegrees.repository.UserInfoRepository;
import com.sixdegrees.repository.UserLoginRepository;
import com.sixdegrees.sdk.exception.ForbiddenException;
import com.sixdegrees.sdk.request.UserInfoRequest;
import com.sixdegrees.sdk.response.UserInfoResponse;
import com.sixdegrees.sdk.service.UserInfoService;
import com.sixdegrees.service.storage.ImageStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class UserInfoServiceImpl implements UserInfoService {

    private final UserInfoRepository userInfoRepository;
    private final UserLoginRepository userLoginRepository;
    private final ImageStorageService imageStorageService;

    @Override
    @Transactional
    public UserInfoResponse editUserInfo(String currentUserId, UserInfoRequest request) {
        UserLogin userLogin = requireActiveLogin(currentUserId);
        UserGender gender = UserGender.fromCode(request.getUserGender());

        UserInfo userInfo = userInfoRepository.findByUserId(userLogin.getId());
        if (userInfo == null) {
            userInfo = new UserInfo().newUserInfo(userLogin.getId());
            userInfo.setUserName(request.getUserName());
            userInfo.setUserGender(gender);
            userInfo.setUserSignature(request.getUserSignature());
            userInfoRepository.insert(userInfo);
        } else {
            int affectedRows = userInfoRepository.updateTextInfo(
                    userInfo.getId(),
                    request.getUserName(),
                    gender,
                    request.getUserSignature(),
                    Instant.now()
            );
            if (affectedRows == 0) {
                throw new IllegalStateException("更新用户信息失败");
            }
        }
        return loadResponse(userLogin.getId());
    }

    @Override
    @Transactional
    public UserInfoResponse editUserProfile(
            String currentUserId,
            Long requestUserId,
            byte[] imageContent,
            String contentType
    ) {
        UserLogin userLogin = requireActiveLogin(currentUserId);
        if (requestUserId == null || !requestUserId.equals(userLogin.getId())) {
            throw new ForbiddenException("userId 与当前登录用户不一致");
        }

        String profileUrl = imageStorageService.storeAvatar(imageContent, contentType);
        UserInfo userInfo = userInfoRepository.findByUserId(userLogin.getId());
        if (userInfo == null) {
            userInfo = new UserInfo().newUserInfo(userLogin.getId());
            userInfo.setUserProfile(profileUrl);
            userInfoRepository.insert(userInfo);
        } else {
            int affectedRows = userInfoRepository.updateProfile(
                    userInfo.getId(),
                    profileUrl,
                    Instant.now()
            );
            if (affectedRows == 0) {
                throw new IllegalStateException("更新用户头像失败");
            }
        }
        return loadResponse(userLogin.getId());
    }

    @Override
    @Transactional
    public UserInfoResponse getUserInfo(String currentUserId, Long requestUserId) {
        UserLogin userLogin = requireActiveLogin(currentUserId);
        if (requestUserId == null || !requestUserId.equals(userLogin.getId())) {
            throw new ForbiddenException("userId 与当前登录用户不一致");
        }

        UserInfo userInfo = userInfoRepository.findByUserId(userLogin.getId());
        if (userInfo == null) {
            userInfoRepository.insert(new UserInfo().newUserInfo(userLogin.getId()));
            return loadResponse(userLogin.getId());
        }
        return toResponse(userInfo);
    }

    private UserLogin requireActiveLogin(String currentUserId) {
        if (currentUserId == null || currentUserId.trim().isEmpty()) {
            throw new IllegalArgumentException("当前登录用户不能为空");
        }
        String userId = currentUserId.trim();
        UserLogin userLogin = userLoginRepository.findActiveByUserId(userId);
        if (userLogin == null) {
            throw new IllegalArgumentException("用户不存在：" + userId);
        }
        return userLogin;
    }

    private UserInfoResponse loadResponse(Long userId) {
        UserInfo userInfo = userInfoRepository.findByUserId(userId);
        if (userInfo == null) {
            throw new IllegalStateException("用户信息不存在");
        }
        return toResponse(userInfo);
    }

    private UserInfoResponse toResponse(UserInfo userInfo) {
        return new UserInfoResponse(
                userInfo.getId(),
                userInfo.getUserId(),
                userInfo.getUserName(),
                userInfo.getUserGender() == null ? null : userInfo.getUserGender().getCode(),
                userInfo.getUserSignature(),
                userInfo.getUserProfile(),
                userInfo.getMoney(),
                userInfo.getCreateTime(),
                userInfo.getUpdateTime()
        );
    }
}
