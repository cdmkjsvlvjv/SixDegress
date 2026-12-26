package com.sixdegrees.service;

import com.sixdegrees.mapper.AppUserMapper;
import com.sixdegrees.repository.entity.AppUser;
import com.sixdegrees.repository.entity.Role;
import com.sixdegrees.sdk.dto.AppUserDto;
import com.sixdegrees.sdk.exception.UsernameAlreadyExistsException;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppUserServiceTest {

    @Mock
    private AppUserMapper appUserMapper;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AppUserServiceImpl appUserService;

    @Test
    void registerHashesPasswordAndAssignsUserRole() {
        when(appUserMapper.selectCount(any())).thenReturn(0L);
        when(passwordEncoder.encode("StrongPass123!")).thenReturn("bcrypt-hash");
        when(appUserMapper.insert(any(AppUser.class))).thenAnswer(invocation -> {
            AppUser user = invocation.getArgument(0);
            user.setId(10L);
            return 1;
        });

        AppUserDto result = appUserService.register("  alice  ", "StrongPass123!");

        assertThat(result.getId()).isEqualTo(10L);
        assertThat(result.getUsername()).isEqualTo("alice");
        assertThat(result.getRole()).isEqualTo("USER");
        assertThat(result.isEnabled()).isTrue();

        ArgumentCaptor<AppUser> captor = ArgumentCaptor.forClass(AppUser.class);
        verify(appUserMapper).insert(captor.capture());
        AppUser saved = captor.getValue();
        assertThat(saved.getUsername()).isEqualTo("alice");
        assertThat(saved.getPasswordHash()).isEqualTo("bcrypt-hash");
        assertThat(saved.getPasswordHash()).isNotEqualTo("StrongPass123!");
        assertThat(saved.getRole()).isEqualTo(Role.USER);
    }

    @Test
    void registerRejectsDuplicateUsername() {
        when(appUserMapper.selectCount(any())).thenReturn(1L);

        assertThatThrownBy(() -> appUserService.register("alice", "StrongPass123!"))
                .isInstanceOf(UsernameAlreadyExistsException.class)
                .hasMessageContaining("alice");

        verify(passwordEncoder, never()).encode(anyString());
        verify(appUserMapper, never()).insert(any(AppUser.class));
    }

    @Test
    void registerRejectsWeakPassword() {
        assertThatThrownBy(() -> appUserService.register("alice", "short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("password");

        verifyNoInteractions(appUserMapper, passwordEncoder);
    }

    @Test
    void registerConvertsUniqueConstraintFailureToUsernameConflict() {
        when(appUserMapper.selectCount(any())).thenReturn(0L);
        when(passwordEncoder.encode("StrongPass123!")).thenReturn("bcrypt-hash");
        when(appUserMapper.insert(any(AppUser.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate username"));

        assertThatThrownBy(() -> appUserService.register("alice", "StrongPass123!"))
                .isInstanceOf(UsernameAlreadyExistsException.class);
    }

    @Test
    void createAdminIfAbsentCreatesAdminWithEncodedPassword() {
        when(appUserMapper.selectCount(any())).thenReturn(0L);
        when(passwordEncoder.encode("AdminPass123!")).thenReturn("admin-hash");

        appUserService.createAdminIfAbsent("admin", "AdminPass123!");

        ArgumentCaptor<AppUser> captor = ArgumentCaptor.forClass(AppUser.class);
        verify(appUserMapper).insert(captor.capture());
        AppUser admin = captor.getValue();
        assertThat(admin.getUsername()).isEqualTo("admin");
        assertThat(admin.getPasswordHash()).isEqualTo("admin-hash");
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    }

    @Test
    void createAdminIfAbsentDoesNotTouchExistingUser() {
        when(appUserMapper.selectCount(any())).thenReturn(1L);

        appUserService.createAdminIfAbsent("admin", "AdminPass123!");

        verify(appUserMapper, never()).insert(any(AppUser.class));
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void getByUsernameThrowsWhenAccountIsMissing() {
        when(appUserMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> appUserService.getByUsername("ghost"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
