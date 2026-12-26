package com.sixdegrees.starter.security;

import com.sixdegrees.sdk.dto.UserLoginDto;
import com.sixdegrees.sdk.response.LoginResponse;
import com.sixdegrees.sdk.service.AuthService;
import com.sixdegrees.sdk.service.UserLoginService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final AuthenticationManager authenticationManager;
    private final UserLoginService userLoginService;
    private final JwtService jwtService;

    @Override
    public LoginResponse login(String userId, String password) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        userId == null ? "" : userId.trim(),
                        password
                )
        );

        UserDetails principal = (UserDetails) authentication.getPrincipal();
        UserLoginDto user = userLoginService.getByUserId(principal.getUsername());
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
