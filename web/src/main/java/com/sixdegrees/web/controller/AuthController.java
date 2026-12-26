package com.sixdegrees.web.controller;

import com.sixdegrees.sdk.dto.AppUserDto;
import com.sixdegrees.sdk.request.LoginRequest;
import com.sixdegrees.sdk.request.RegisterRequest;
import com.sixdegrees.sdk.response.LoginResponse;
import com.sixdegrees.sdk.service.AppUserService;
import com.sixdegrees.sdk.service.AuthService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.security.Principal;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AppUserService appUserService;

    public AuthController(AuthService authService, AppUserService appUserService) {
        this.authService = authService;
        this.appUserService = appUserService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AppUserDto register(@Valid @RequestBody RegisterRequest request) {
        return appUserService.register(request.getUsername(), request.getPassword());
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request.getUsername(), request.getPassword());
    }

    @GetMapping("/me")
    public AppUserDto me(Principal principal) {
        return appUserService.getByUsername(principal.getName());
    }
}
