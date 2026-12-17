package com.ashutosh.notification_service.security;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.security.Principal;

/**
 * Authenticated user context forwarded by API-GATEWAY-SERVICE after JWT verification.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPrincipal implements Serializable, Principal {

    private static final long serialVersionUID = 1L;

    private String userId;
    private String email;
    private String role;

    @Override
    public String getName() {
        return userId != null && !userId.isBlank() ? userId : email;
    }

    public boolean isAdmin() {
        if (role == null) {
            return false;
        }
        String normalized = role.trim();
        return "ROLE_ADMIN".equalsIgnoreCase(normalized) || "ADMIN".equalsIgnoreCase(normalized);
    }
}
