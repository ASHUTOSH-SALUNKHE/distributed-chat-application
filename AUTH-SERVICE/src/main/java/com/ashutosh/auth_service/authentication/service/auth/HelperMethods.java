package com.ashutosh.auth_service.authentication.service.auth;

import com.ashutosh.auth_service.authentication.exception.ResourceNotFoundException;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.UUID;

@Service
@AllArgsConstructor
public class HelperMethods {

    private final UserRepository userRepository;

    /**
     * Returns the user's UUID by email using a lightweight projection query.
     */
    public UUID getUserId(String email) {
        String normalizedEmail = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        return userRepository.findIdByEmail(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
