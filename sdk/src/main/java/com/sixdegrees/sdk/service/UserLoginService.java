package com.sixdegrees.sdk.service;

import com.sixdegrees.sdk.dto.UserLoginDto;

public interface UserLoginService {

    UserLoginDto register(String userId, String password);

    UserLoginDto getByUserId(String userId);

    UserLoginDto changePassword(String currentUserId, String requestUserId, String newPassword);
}
