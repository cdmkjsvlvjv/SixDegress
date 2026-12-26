package com.sixdegrees.service;

import com.sixdegrees.entity.UserLogin;
import com.sixdegrees.repository.UserLoginRepository;
import com.sixdegrees.sdk.dto.UserLoginDto;
import com.sixdegrees.sdk.exception.UserAlreadyExistsException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserLoginServiceTest {

    @Mock
    private UserLoginRepository userLoginRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserLoginServiceImpl userLoginService;

    @Test
    void registerHashesPasswordAndStoresActiveUser() {
        when(userLoginRepository.existsByUserId("alice")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass123!")).thenReturn("bcrypt-hash");
        doAnswer(invocation -> {
            UserLogin user = invocation.getArgument(0);
            user.setId(10L);
            return null;
        }).when(userLoginRepository).insert(any(UserLogin.class));

        UserLoginDto result = userLoginService.register("  alice  ", "StrongPass123!");

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.getUserId()).isEqualTo("alice");
        assertThat(result.getDeleted()).isEqualTo(UserLogin.ACTIVE);
        assertThat(result.getCreateTime()).isNotNull();
        assertThat(result.getUpdateTime()).isNotNull();

        ArgumentCaptor<UserLogin> captor = ArgumentCaptor.forClass(UserLogin.class);
        verify(userLoginRepository).insert(captor.capture());
        UserLogin saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo("alice");
        assertThat(saved.getPassword()).isEqualTo("bcrypt-hash");
        assertThat(saved.getPassword()).isNotEqualTo("StrongPass123!");
        assertThat(saved.getDeleted()).isEqualTo(UserLogin.ACTIVE);
    }

    @Test
    void registerRejectsDuplicateUserId() {
        when(userLoginRepository.existsByUserId("alice")).thenReturn(true);

        assertThatThrownBy(() -> userLoginService.register("alice", "StrongPass123!"))
                .isInstanceOf(UserAlreadyExistsException.class)
                .hasMessageContaining("alice");

        verify(passwordEncoder, never()).encode(anyString());
        verify(userLoginRepository, never()).insert(any(UserLogin.class));
    }

    @Test
    void registerRejectsWeakPassword() {
        assertThatThrownBy(() -> userLoginService.register("alice", "short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("password");

        verifyNoInteractions(userLoginRepository, passwordEncoder);
    }

    @Test
    void registerConvertsUniqueConstraintFailureToUserConflict() {
        when(userLoginRepository.existsByUserId("alice")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass123!")).thenReturn("bcrypt-hash");
        doThrow(new DataIntegrityViolationException("duplicate user id"))
                .when(userLoginRepository).insert(any(UserLogin.class));

        assertThatThrownBy(() -> userLoginService.register("alice", "StrongPass123!"))
                .isInstanceOf(UserAlreadyExistsException.class);
    }

    @Test
    void getByUserIdThrowsWhenAccountIsMissing() {
        when(userLoginRepository.findActiveByUserId("ghost")).thenReturn(null);

        assertThatThrownBy(() -> userLoginService.getByUserId("ghost"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void getByUserIdReturnsProfileWithoutPassword() {
        UserLogin user = new UserLogin("alice", "bcrypt-hash");
        user.setId(7L);
        when(userLoginRepository.findActiveByUserId("alice")).thenReturn(user);

        UserLoginDto result = userLoginService.getByUserId(" alice ");

        assertThat(result.getId()).isEqualTo(7L);
        assertThat(result.getUserId()).isEqualTo("alice");
        assertThat(result.getDeleted()).isEqualTo(UserLogin.ACTIVE);
    }
}
