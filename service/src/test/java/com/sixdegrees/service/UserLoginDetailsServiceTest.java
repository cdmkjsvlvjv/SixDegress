package com.sixdegrees.service;

import com.sixdegrees.entity.UserLogin;
import com.sixdegrees.repository.UserLoginRepository;
import com.sixdegrees.service.security.UserLoginDetailsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserLoginDetailsServiceTest {

    @Mock
    private UserLoginRepository userLoginRepository;

    @InjectMocks
    private UserLoginDetailsService userLoginDetailsService;

    @Test
    void mapsActiveLoginToSpringSecurityUserWithoutAuthorities() {
        when(userLoginRepository.findActiveByUserId("alice"))
                .thenReturn(new UserLogin("alice", "bcrypt-hash"));

        UserDetails userDetails = userLoginDetailsService.loadUserByUsername(" alice ");

        assertThat(userDetails.getUsername()).isEqualTo("alice");
        assertThat(userDetails.getPassword()).isEqualTo("bcrypt-hash");
        assertThat(userDetails.isEnabled()).isTrue();
        assertThat(userDetails.getAuthorities()).isEmpty();
    }

    @Test
    void throwsWhenDatabaseUserIsMissing() {
        when(userLoginRepository.findActiveByUserId("ghost")).thenReturn(null);

        assertThatThrownBy(() -> userLoginDetailsService.loadUserByUsername("ghost"))
                .isInstanceOf(UsernameNotFoundException.class);
    }
}
