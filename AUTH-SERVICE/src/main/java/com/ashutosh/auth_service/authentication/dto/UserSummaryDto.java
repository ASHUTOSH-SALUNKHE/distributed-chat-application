package com.ashutosh.auth_service.authentication.dto;

import java.util.UUID;

public record UserSummaryDto(
        UUID userId,
        String fullName,
        String email
) {}
