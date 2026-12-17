package com.ashutosh.auth_service.authentication.service.jwt;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.UUID;


@Data
@NoArgsConstructor
@AllArgsConstructor
public class SessionData implements Serializable {

    private UUID userId;          // Prefer userId over email
    private String refreshToken;    // Current valid refresh token
    private String previousToken;   // For rotation grace period
    private String role;            // Cached role to avoid DB lookup
    private long createdAt;         // When session started
    private long lastUsedAt;        // For idle refresh check (rolling)
    private long expiresAt;         // Idle expiry (7 days)
    private long maxExpiresAt;      // Absolute expiry (30 days)


}