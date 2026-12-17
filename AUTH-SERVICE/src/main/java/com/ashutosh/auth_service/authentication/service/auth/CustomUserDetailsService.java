package com.ashutosh.auth_service.authentication.service.auth;

import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@RequiredArgsConstructor
@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    @Override
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        String rawRole = user.getRole();
        String role;
        if (rawRole == null || rawRole.isBlank()) {
            role = "ROLE_USER";
        } else {
            String trimmed = rawRole.trim();
            role = trimmed.startsWith("ROLE_") ? trimmed : "ROLE_" + trimmed;
        }

        boolean active = Boolean.TRUE.equals(user.getIsActive());

        return org.springframework.security.core.userdetails.User.withUsername(user.getEmail())
                .password(user.getPasswordHash())
                .authorities(List.of(new SimpleGrantedAuthority(role)))
                .disabled(!active)
                .build();
    }
}
