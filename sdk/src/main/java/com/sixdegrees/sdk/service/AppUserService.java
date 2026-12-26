package com.sixdegrees.sdk.service;

import com.sixdegrees.sdk.dto.AppUserDto;

public interface AppUserService {

    AppUserDto register(String username, String password);

    void createAdminIfAbsent(String username, String password);

    AppUserDto getByUsername(String username);
}
