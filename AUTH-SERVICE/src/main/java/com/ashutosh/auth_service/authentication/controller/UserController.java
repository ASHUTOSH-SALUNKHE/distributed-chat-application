package com.ashutosh.auth_service.authentication.controller;

import com.ashutosh.auth_service.authentication.dto.UserProfileDto;
import com.ashutosh.auth_service.authentication.dto.UserSummaryDto;
import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.exception.ResourceNotFoundException;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/users")
public class UserController {

    private static final int MAX_SEARCH_RESULTS = 20;

    private final UserRepository userRepository;

    @GetMapping("/me")
    public ResponseEntity<UserProfileDto> getCurrentUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ResourceNotFoundException("User not found");
        }

        User user;
        if (authentication.getDetails() instanceof UUID userId) {
            user = userRepository.findByIdAndIsActiveTrue(userId)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        } else {
            String normalizedEmail = authentication.getName().trim().toLowerCase(Locale.ROOT);
            user = userRepository.findByEmailIgnoreCaseAndIsActiveTrue(normalizedEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        }

        return ResponseEntity.ok(new UserProfileDto(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole()
        ));
    }

    @GetMapping("/lookup")
    public ResponseEntity<UserSummaryDto> lookupByEmail(@RequestParam("email") String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCaseAndIsActiveTrue(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        return ResponseEntity.ok(new UserSummaryDto(
                user.getId(),
                user.getName(),
                user.getEmail()
        ));
    }

    @GetMapping("/search")
    public ResponseEntity<List<UserSummaryDto>> searchUsers(@RequestParam(name = "q", defaultValue = "") String q) {
        String trimmed = q == null ? "" : q.trim();
        if (trimmed.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }

        String escaped = escapeLikeWildcards(trimmed);
        List<UserSummaryDto> results = userRepository.searchActiveUsers(escaped, PageRequest.of(0, MAX_SEARCH_RESULTS))
                .stream()
                .map(user -> new UserSummaryDto(user.getId(), user.getName(), user.getEmail()))
                .toList();

        return ResponseEntity.ok(results);
    }

    private String escapeLikeWildcards(String input) {
        return input
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
