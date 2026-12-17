package com.ashutosh.auth_service.authentication.service.auth;

import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void testLoadsActiveUserWithRolePrefixNormalized() {
        User admin = new User();
        admin.setEmail("admin@chatapp.local");
        admin.setPasswordHash("hashed");
        admin.setRole("ADMIN");
        admin.setIsActive(true);

        when(userRepository.findByEmailIgnoreCase("admin@chatapp.local")).thenReturn(Optional.of(admin));

        UserDetails details = customUserDetailsService.loadUserByUsername(" Admin@ChatApp.local ");
        assertTrue(details.isEnabled());
        assertTrue(details.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
    }

    @Test
    void testDisabledUserMarkedDisabled() {
        User inactive = new User();
        inactive.setEmail("locked@chatapp.local");
        inactive.setPasswordHash("hashed");
        inactive.setRole("ROLE_USER");
        inactive.setIsActive(false);

        when(userRepository.findByEmailIgnoreCase("locked@chatapp.local")).thenReturn(Optional.of(inactive));

        UserDetails details = customUserDetailsService.loadUserByUsername("locked@chatapp.local");
        assertFalse(details.isEnabled());
    }

    @Test
    void testMissingUserThrowsUsernameNotFound() {
        when(userRepository.findByEmailIgnoreCase("nobody@chatapp.local")).thenReturn(Optional.empty());
        assertThrows(UsernameNotFoundException.class,
                () -> customUserDetailsService.loadUserByUsername("nobody@chatapp.local"));
    }
}
