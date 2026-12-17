package com.ashutosh.auth_service.authentication.dto;

import java.util.UUID;

public record UserProfileDto(
        UUID userId,
        String fullName,
        String email,
        String role
) {}
