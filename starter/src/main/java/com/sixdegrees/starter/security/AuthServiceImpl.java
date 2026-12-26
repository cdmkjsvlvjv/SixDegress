package com.sixdegrees.starter.security;

import com.sixdegrees.sdk.dto.AppUserDto;
import com.sixdegrees.sdk.response.LoginResponse;
import com.sixdegrees.sdk.service.AppUserService;
import com.sixdegrees.sdk.service.AuthService;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

@Service
public class AuthServiceImpl implements AuthService {

    private final AuthenticationManager authenticationManager;
    private final AppUserService appUserService;
    private final JwtService jwtService;

    public AuthServiceImpl(
            AuthenticationManager authenticationManager,
            AppUserService appUserService,
            JwtService jwtService
    ) {
        this.authenticationManager = authenticationManager;
        this.appUserService = appUserService;
        this.jwtService = jwtService;
    }

    @Override
    public LoginResponse login(String username, String password) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        username == null ? "" : username.trim(),
                        password
                )
        );

        UserDetails principal = (UserDetails) authentication.getPrincipal();
        AppUserDto user = appUserService.getByUsername(principal.getUsername());
        JwtService.IssuedToken issuedToken = jwtService.issue(principal);

        return new LoginResponse(
                issuedToken.getValue(),
                "Bearer",
                issuedToken.getExpiresInSeconds(),
                issuedToken.getExpiresAt(),
                user
        );
    }
}
