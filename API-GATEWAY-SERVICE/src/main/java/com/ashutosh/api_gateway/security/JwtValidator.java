package com.ashutosh.api_gateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Set;
import java.util.UUID;

/**
 * Validates incoming JWT access tokens against the shared platform contract:
 * issuer, audience, token_type, expiration, jti, subject, UUID userId, and role.
 */
@Slf4j
@Component
public class JwtValidator {

    public static final String EXPECTED_ISSUER = "chat-auth-service";
    public static final String EXPECTED_AUDIENCE = "chat-platform";
    public static final String EXPECTED_TOKEN_TYPE = "ACCESS";
    public static final String CLAIM_TOKEN_TYPE = "token_type";
    public static final String CLAIM_USER_ID = "userId";
    public static final String CLAIM_ROLE = "role";

    @Value("${spring.jwt.secret}")
    private String secret;

    private SecretKey secretKey;

    @PostConstruct
    public void init() {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("spring.jwt.secret must be configured and non-blank");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "JWT secret must be at least 256 bits (32 bytes). Current length: " + keyBytes.length + " bytes");
        }
        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
    }

    public enum ValidationStatus {
        VALID,
        EXPIRED,
        INVALID
    }

    public ValidationResult validate(String token) {
        if (token == null || token.isBlank()) {
            return new ValidationResult(ValidationStatus.INVALID, null, "Token is missing or blank");
        }

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(secretKey)
                    .requireIssuer(EXPECTED_ISSUER)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            if (claims.getExpiration() == null) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token is missing required expiration claim");
            }
            if (!claims.getExpiration().after(new Date())) {
                return new ValidationResult(ValidationStatus.EXPIRED, null, "Token has expired");
            }

            Set<String> audience = claims.getAudience();
            if (audience == null || !audience.contains(EXPECTED_AUDIENCE)) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token audience does not contain required target");
            }

            Object tokenType = claims.get(CLAIM_TOKEN_TYPE);
            if (!(tokenType instanceof String tokenTypeStr) || !EXPECTED_TOKEN_TYPE.equals(tokenTypeStr)) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Invalid or missing token_type claim");
            }

            String jti = claims.getId();
            if (jti == null || jti.isBlank()) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token is missing required jti claim");
            }

            String subject = claims.getSubject();
            if (subject == null || subject.isBlank()) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token is missing required subject claim");
            }

            Object userIdObj = claims.get(CLAIM_USER_ID);
            if (!(userIdObj instanceof String userIdStr) || userIdStr.isBlank()) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token is missing required userId claim");
            }
            try {
                UUID.fromString(userIdStr);
            } catch (IllegalArgumentException ex) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token userId claim is not a valid UUID");
            }

            Object roleObj = claims.get(CLAIM_ROLE);
            if (!(roleObj instanceof String roleStr) || roleStr.isBlank()) {
                return new ValidationResult(ValidationStatus.INVALID, null, "Token is missing required role claim");
            }

            return new ValidationResult(ValidationStatus.VALID, claims, "Token is valid");
        } catch (ExpiredJwtException ex) {
            log.warn("[JwtValidator] Token is expired: {}", ex.getMessage());
            return new ValidationResult(ValidationStatus.EXPIRED, null, "Token has expired");
        } catch (JwtException | IllegalArgumentException ex) {
            log.warn("[JwtValidator] Token validation failed: {}", ex.getMessage());
            return new ValidationResult(ValidationStatus.INVALID, null, "Token signature or structure is invalid");
        }
    }

    public record ValidationResult(ValidationStatus status, Claims claims, String message) {
        public boolean isValid() {
            return status == ValidationStatus.VALID;
        }

        public String getUserId() {
            if (claims == null) {
                return null;
            }
            Object val = claims.get(CLAIM_USER_ID);
            return val instanceof String s && !s.isBlank() ? s : null;
        }

        public String getEmail() {
            if (claims == null) {
                return null;
            }
            String sub = claims.getSubject();
            return sub != null && !sub.isBlank() ? sub : null;
        }

        public String getRole() {
            if (claims == null) {
                return null;
            }
            Object val = claims.get(CLAIM_ROLE);
            return val instanceof String s && !s.isBlank() ? s : null;
        }

        public String getJti() {
            if (claims == null) {
                return null;
            }
            String id = claims.getId();
            return id != null && !id.isBlank() ? id : null;
        }

        public Long getIssuedAtMillis() {
            if (claims == null || claims.getIssuedAt() == null) {
                return null;
            }
            return claims.getIssuedAt().getTime();
        }
    }
}
