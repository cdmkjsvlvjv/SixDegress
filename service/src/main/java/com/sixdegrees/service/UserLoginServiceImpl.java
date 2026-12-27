package com.sixdegrees.service;

import com.sixdegrees.entity.UserLogin;
import com.sixdegrees.repository.UserLoginRepository;
import com.sixdegrees.sdk.dto.UserLoginDto;
import com.sixdegrees.sdk.exception.ForbiddenException;
import com.sixdegrees.sdk.exception.UserAlreadyExistsException;
import com.sixdegrees.sdk.service.UserLoginService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Service
@RequiredArgsConstructor
public class UserLoginServiceImpl implements UserLoginService {

    private static final int MAX_USER_ID_LENGTH = 32;
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 72;
    private static final int MAX_PASSWORD_BYTES = 72;

    private final UserLoginRepository userLoginRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public UserLoginDto register(String userId, String password) {
        String normalizedUserId = normalizeUserId(userId);
        validatePassword(password);

        if (userLoginRepository.existsByUserId(normalizedUserId)) {
            throw new UserAlreadyExistsException(normalizedUserId);
        }

        UserLogin userLogin = new UserLogin(
                normalizedUserId,
                passwordEncoder.encode(password)
        );

        try {
            userLoginRepository.insert(userLogin);
            return toDto(userLogin);
        } catch (DataIntegrityViolationException exception) {
            throw new UserAlreadyExistsException(normalizedUserId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserLoginDto getByUserId(String userId) {
        String normalizedUserId = normalizeUserId(userId);
        UserLogin userLogin = userLoginRepository.findActiveByUserId(normalizedUserId);
        if (userLogin == null) {
            throw new UsernameNotFoundException("用户不存在：" + normalizedUserId);
        }
        return toDto(userLogin);
    }

    @Override
    @Transactional
    public UserLoginDto changePassword(String currentUserId, String requestUserId, String newPassword) {
        String tokenUserId = normalizeUserId(currentUserId);
        String submittedUserId = normalizeUserId(requestUserId);

        if (!tokenUserId.equals(submittedUserId)) {
            throw new ForbiddenException("userId 与当前登录用户不一致");
        }
        validatePassword(newPassword);

        UserLogin userLogin = userLoginRepository.findActiveByUserId(tokenUserId);
        if (userLogin == null) {
            throw new IllegalArgumentException("用户不存在：" + tokenUserId);
        }

        int affectedRows = userLoginRepository.updatePasswordByUserId(
                tokenUserId,
                passwordEncoder.encode(newPassword)
        );
        if (affectedRows == 0) {
            throw new IllegalArgumentException("用户不存在：" + tokenUserId);
        }

        UserLogin updatedUserLogin = userLoginRepository.findActiveByUserId(tokenUserId);
        if (updatedUserLogin == null) {
            throw new IllegalStateException("修改密码后用户不存在：" + tokenUserId);
        }
        return toDto(updatedUserLogin);
    }

    private UserLoginDto toDto(UserLogin userLogin) {
        return new UserLoginDto(
                userLogin.getId(),
                userLogin.getUserId(),
                userLogin.getDeleted(),
                userLogin.getCreateTime(),
                userLogin.getUpdateTime()
        );
    }

    private String normalizeUserId(String userId) {
        if (userId == null || userId.trim().isEmpty()) {
            throw new IllegalArgumentException("userId 不能为空");
        }
        String value = userId.trim();
        if (value.length() > MAX_USER_ID_LENGTH) {
            throw new IllegalArgumentException("userId 长度不能超过 " + MAX_USER_ID_LENGTH);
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
        if (password.length() > MAX_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("password 长度不能超过 " + MAX_PASSWORD_LENGTH);
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new IllegalArgumentException("password UTF-8 编码后不能超过 " + MAX_PASSWORD_BYTES + " 字节");
        }
    }
}
