package com.sixdegrees.sdk.service;

import com.sixdegrees.sdk.response.LoginResponse;

public interface AuthService {

    LoginResponse login(String username, String password);
}
