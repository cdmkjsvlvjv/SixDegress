package com.sixdegrees.service;

import com.sixdegrees.mapper.AppUserMapper;
import com.sixdegrees.repository.entity.AppUser;
import com.sixdegrees.repository.entity.Role;
import com.sixdegrees.service.security.AppUserDetailsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppUserDetailsServiceTest {

    @Mock
    private AppUserMapper appUserMapper;

    @InjectMocks
    private AppUserDetailsService appUserDetailsService;

    @Test
    void mapsDatabaseUserAndRoleToSpringSecurityUser() {
        when(appUserMapper.selectOne(any()))
                .thenReturn(new AppUser("alice", "bcrypt-hash", Role.USER));

        UserDetails userDetails = appUserDetailsService.loadUserByUsername(" alice ");

        assertThat(userDetails.getUsername()).isEqualTo("alice");
        assertThat(userDetails.getPassword()).isEqualTo("bcrypt-hash");
        assertThat(userDetails.isEnabled()).isTrue();
        assertThat(userDetails.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
    }

    @Test
    void throwsWhenDatabaseUserIsMissing() {
        when(appUserMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> appUserDetailsService.loadUserByUsername("ghost"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
