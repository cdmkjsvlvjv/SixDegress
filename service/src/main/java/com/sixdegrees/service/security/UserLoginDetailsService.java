package com.sixdegrees.service.security;

import com.sixdegrees.entity.UserLogin;
import com.sixdegrees.repository.UserLoginRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;

@Service
@RequiredArgsConstructor
public class UserLoginDetailsService implements UserDetailsService {

    private static final String LOGIN_FAILURE_MESSAGE = "用户ID或密码错误";

    private final UserLoginRepository userLoginRepository;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String userId) throws UsernameNotFoundException {
        if (userId == null || userId.trim().isEmpty()) {
            throw new UsernameNotFoundException(LOGIN_FAILURE_MESSAGE);
        }

        UserLogin userLogin = userLoginRepository.findActiveByUserId(userId.trim());
        if (userLogin == null) {
            throw new UsernameNotFoundException(LOGIN_FAILURE_MESSAGE);
        }

        return User.withUsername(userLogin.getUserId())
                .password(userLogin.getPassword())
                .disabled(userLogin.getDeleted() == null
                        || userLogin.getDeleted() != UserLogin.ACTIVE)
                .authorities(Collections.<GrantedAuthority>emptyList())
                .build();
    }
}
