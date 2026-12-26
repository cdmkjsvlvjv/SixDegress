package com.sixdegrees.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.sixdegrees.mapper.AppUserMapper;
import com.sixdegrees.repository.entity.AppUser;
import com.sixdegrees.repository.entity.Role;
import com.sixdegrees.sdk.dto.AppUserDto;
import com.sixdegrees.sdk.exception.UsernameAlreadyExistsException;
import com.sixdegrees.sdk.service.AppUserService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

@Service
public class AppUserServiceImpl implements AppUserService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{3,50}$");
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_BYTES = 72;

    private final AppUserMapper appUserMapper;
    private final PasswordEncoder passwordEncoder;

    public AppUserServiceImpl(AppUserMapper appUserMapper, PasswordEncoder passwordEncoder) {
        this.appUserMapper = appUserMapper;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public AppUserDto register(String username, String password) {
        String normalizedUsername = normalizeUsername(username);
        validatePassword(password);

        if (usernameExists(normalizedUsername)) {
            throw new UsernameAlreadyExistsException(normalizedUsername);
        }

        AppUser user = new AppUser(
                normalizedUsername,
                passwordEncoder.encode(password),
                Role.USER
        );

        try {
            appUserMapper.insert(user);
            return toDto(user);
        } catch (DataIntegrityViolationException exception) {
            throw new UsernameAlreadyExistsException(normalizedUsername);
        }
    }

    @Override
    @Transactional
    public void createAdminIfAbsent(String username, String password) {
        String normalizedUsername = normalizeUsername(username);
        validatePassword(password);

        if (usernameExists(normalizedUsername)) {
            return;
        }

        AppUser admin = new AppUser(
                normalizedUsername,
                passwordEncoder.encode(password),
                Role.ADMIN
        );
        appUserMapper.insert(admin);
    }

    @Override
    @Transactional(readOnly = true)
    public AppUserDto getByUsername(String username) {
        AppUser user = appUserMapper.selectOne(
                Wrappers.<AppUser>lambdaQuery().eq(AppUser::getUsername, username)
        );
        if (user == null) {
            throw new UsernameNotFoundException("用户不存在：" + username);
        }
        return toDto(user);
    }

    private boolean usernameExists(String username) {
        Long count = appUserMapper.selectCount(
                Wrappers.<AppUser>lambdaQuery().eq(AppUser::getUsername, username)
        );
        return count != null && count > 0;
    }

    private AppUserDto toDto(AppUser user) {
        return new AppUserDto(
                user.getId(),
                user.getUsername(),
                user.getRole().name(),
                user.isEnabled(),
                user.getCreatedAt()
        );
    }

    private String normalizeUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            throw new IllegalArgumentException("username 不能为空");
        }
        String value = username.trim();
        if (!USERNAME_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("username 只能包含字母、数字、下划线，长度 3-50");
        }
        return value;
    }

    private void validatePassword(String password) {
        if (password == null || password.trim().isEmpty()) {
            throw new IllegalArgumentException("password 不能为空");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("password 长度不能少于 " + MIN_PASSWORD_LENGTH);
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new IllegalArgumentException("password UTF-8 编码后不能超过 " + MAX_PASSWORD_BYTES + " 字节");
        }
    }
}
