package com.ashutosh.auth_service.authentication.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.UUID;

@Data
@AllArgsConstructor
public class AuthTokenDto {
    private String accessToken;
    private UUID userId;
}
