package com.ashutosh.auth_service.authentication.service.jwt;

import com.ashutosh.auth_service.authentication.config.JwtConfig;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Getter
@Service
@RequiredArgsConstructor
public class JwtService {

    public static final String ISSUER = "chat-auth-service";
    public static final String ACCESS_AUDIENCE = "chat-platform";
    public static final String REFRESH_AUDIENCE = "chat-auth-refresh";
    public static final String TOKEN_TYPE_ACCESS = "ACCESS";
    public static final String TOKEN_TYPE_REFRESH = "REFRESH";

    private final JwtConfig jwtConfig;

    public enum TokenValidationResult { VALID, EXPIRED, INVALID }

    public record AccessTokenClaims(
            String jti,
            String email,
            UUID userId,
            String role,
            Date issuedAt,
            Date expiration
    ) {}

    public record AccessTokenValidationResult(
            TokenValidationResult status,
            AccessTokenClaims claims
    ) {}

    public record RefreshTokenClaims(
            String jti,
            String email,
            Date issuedAt,
            Date expiration
    ) {}

    public record RefreshTokenValidationResult(
            TokenValidationResult status,
            RefreshTokenClaims claims
    ) {}

    /**
     * Generates an access token matching the shared platform JWT contract.
     */
    public String generateAccessToken(String email, UUID userId, String role) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email must not be blank");
        }
        if (userId == null) {
            throw new IllegalArgumentException("userId must not be null");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String effectiveRole = (role == null || role.isBlank()) ? "ROLE_USER" : role.trim();
        Date now = new Date();
        Date expiration = new Date(now.getTime() + 1000L * jwtConfig.getAccessTokenExpiration());

        log.debug("[JwtService] Generating Access Token with expiry: {} seconds", jwtConfig.getAccessTokenExpiration());
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(normalizedEmail)
                .issuer(ISSUER)
                .audience().add(ACCESS_AUDIENCE).and()
                .claim("token_type", TOKEN_TYPE_ACCESS)
                .claim("userId", userId.toString())
                .claim("role", effectiveRole)
                .issuedAt(now)
                .expiration(expiration)
                .signWith(jwtConfig.getSecretKey())
                .compact();
    }

    /**
     * Generates a refresh token carrying minimal claims and dedicated audience/type.
     */
    public String generateRefreshToken(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email must not be blank");
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        Date now = new Date();
        Date expiration = new Date(now.getTime() + 1000L * jwtConfig.getRefreshTokenExpiration());

        log.debug("[JwtService] Generating Refresh Token with expiry: {} seconds", jwtConfig.getRefreshTokenExpiration());
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(normalizedEmail)
                .issuer(ISSUER)
                .audience().add(REFRESH_AUDIENCE).and()
                .claim("token_type", TOKEN_TYPE_REFRESH)
                .issuedAt(now)
                .expiration(expiration)
                .signWith(jwtConfig.getSecretKey())
                .compact();
    }

    /**
     * Single-pass parse and strict validation of an access token.
     */
    public AccessTokenValidationResult parseAndValidateAccessToken(String token) {
        if (token == null || token.isBlank()) {
            return new AccessTokenValidationResult(TokenValidationResult.INVALID, null);
        }
        try {
            Claims claims = parseSignedClaims(token);
            Date expiration = claims.getExpiration();
            if (expiration == null) {
                return new AccessTokenValidationResult(TokenValidationResult.INVALID, null);
            }
            if (!expiration.after(new Date())) {
                return new AccessTokenValidationResult(TokenValidationResult.EXPIRED, null);
            }

            Set<String> audience = claims.getAudience();
            String tokenType = claims.get("token_type", String.class);
            String jti = claims.getId();
            String email = claims.getSubject();
            UUID userId = parseUuidSafely(claims.get("userId"));
            String role = claims.get("role", String.class);

            if (audience == null || !audience.contains(ACCESS_AUDIENCE)
                    || !TOKEN_TYPE_ACCESS.equals(tokenType)
                    || jti == null || jti.isBlank()
                    || email == null || email.isBlank()
                    || userId == null
                    || role == null || role.isBlank()) {
                return new AccessTokenValidationResult(TokenValidationResult.INVALID, null);
            }

            AccessTokenClaims parsed = new AccessTokenClaims(
                    jti,
                    email.trim().toLowerCase(Locale.ROOT),
                    userId,
                    role,
                    claims.getIssuedAt(),
                    expiration
            );
            return new AccessTokenValidationResult(TokenValidationResult.VALID, parsed);
        } catch (ExpiredJwtException ex) {
            log.warn("[JwtService] Access token is expired");
            return new AccessTokenValidationResult(TokenValidationResult.EXPIRED, null);
        } catch (JwtException | IllegalArgumentException ex) {
            log.warn("[JwtService] Access token validation failed: {}", ex.getMessage());
            return new AccessTokenValidationResult(TokenValidationResult.INVALID, null);
        }
    }

    /**
     * Single-pass parse and strict validation of a refresh token.
     */
    public RefreshTokenValidationResult parseAndValidateRefreshToken(String token) {
        if (token == null || token.isBlank()) {
            return new RefreshTokenValidationResult(TokenValidationResult.INVALID, null);
        }
        try {
            Claims claims = parseSignedClaims(token);
            Date expiration = claims.getExpiration();
            if (expiration == null) {
                return new RefreshTokenValidationResult(TokenValidationResult.INVALID, null);
            }
            if (!expiration.after(new Date())) {
                return new RefreshTokenValidationResult(TokenValidationResult.EXPIRED, null);
            }

            Set<String> audience = claims.getAudience();
            String tokenType = claims.get("token_type", String.class);
            String jti = claims.getId();
            String email = claims.getSubject();

            if (audience == null || !audience.contains(REFRESH_AUDIENCE)
                    || !TOKEN_TYPE_REFRESH.equals(tokenType)
                    || jti == null || jti.isBlank()
                    || email == null || email.isBlank()) {
                return new RefreshTokenValidationResult(TokenValidationResult.INVALID, null);
            }

            RefreshTokenClaims parsed = new RefreshTokenClaims(
                    jti,
                    email.trim().toLowerCase(Locale.ROOT),
                    claims.getIssuedAt(),
                    expiration
            );
            return new RefreshTokenValidationResult(TokenValidationResult.VALID, parsed);
        } catch (ExpiredJwtException ex) {
            log.warn("[JwtService] Refresh token is expired");
            return new RefreshTokenValidationResult(TokenValidationResult.EXPIRED, null);
        } catch (JwtException | IllegalArgumentException ex) {
            log.warn("[JwtService] Refresh token validation failed: {}", ex.getMessage());
            return new RefreshTokenValidationResult(TokenValidationResult.INVALID, null);
        }
    }

    public TokenValidationResult validateToken(String token) {
        return parseAndValidateAccessToken(token).status();
    }

    public TokenValidationResult validateRefreshToken(String token) {
        return parseAndValidateRefreshToken(token).status();
    }

    public String getEmailFromToken(String token) {
        return parseSignedClaims(token).getSubject();
    }

    public String getRoleFromToken(String token) {
        Object role = parseSignedClaims(token).get("role");
        return role != null && !role.toString().isBlank() ? role.toString() : "ROLE_USER";
    }

    public UUID getUserIdFromToken(String token) {
        return parseUuidSafely(parseSignedClaims(token).get("userId"));
    }

    private Claims parseSignedClaims(String token) {
        return Jwts.parser()
                .verifyWith(jwtConfig.getSecretKey())
                .requireIssuer(ISSUER)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private UUID parseUuidSafely(Object rawUserId) {
        if (rawUserId == null) {
            return null;
        }
        String text = rawUserId.toString().trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
