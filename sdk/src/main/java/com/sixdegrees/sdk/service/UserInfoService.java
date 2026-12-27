package com.sixdegrees.sdk.service;

import com.sixdegrees.sdk.request.UserInfoRequest;
import com.sixdegrees.sdk.response.UserInfoResponse;

public interface UserInfoService {

    UserInfoResponse editUserInfo(String currentUserId, UserInfoRequest request);

    UserInfoResponse editUserProfile(
            String currentUserId,
            Long requestUserId,
            byte[] imageContent,
            String contentType
    );

    UserInfoResponse getUserInfo(String currentUserId, Long requestUserId);
}
