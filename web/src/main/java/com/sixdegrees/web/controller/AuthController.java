package com.sixdegrees.web.controller;

import com.sixdegrees.sdk.dto.UserLoginDto;
import com.sixdegrees.sdk.request.LoginRequest;
import com.sixdegrees.sdk.request.RegisterRequest;
import com.sixdegrees.sdk.response.LoginResponse;
import com.sixdegrees.sdk.result.Result;
import com.sixdegrees.sdk.service.AuthService;
import com.sixdegrees.sdk.service.UserLoginService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.security.Principal;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final UserLoginService userLoginService;

    @PostMapping("/register")
    public Result<UserLoginDto> register(@Valid @RequestBody RegisterRequest request) {
        return Result.success(userLoginService.register(request.getUserId(), request.getPassword()));
    }

    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.success(authService.login(request.getUserId(), request.getPassword()));
    }

    @GetMapping("/me")
    public Result<UserLoginDto> me(Principal principal) {
        return Result.success(userLoginService.getByUserId(principal.getName()));
    }
}
