package com.ashutosh.auth_service.authentication.service.jwt;

import com.ashutosh.auth_service.authentication.config.JwtConfig;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private JwtService jwtService;
    private JwtConfig jwtConfig;

    @BeforeEach
    void setUp() {
        jwtConfig = new JwtConfig();
        jwtConfig.setSecret("7f4e9b2c8d1a6f3e5b0c9d8a7e6f5c4b3a2d1e0f9a8b7c6d5e4f3a2b1c0d9e8f");
        jwtConfig.setAccessTokenExpiration(600);
        jwtConfig.setRefreshTokenExpiration(604800);
        jwtConfig.validate();

        jwtService = new JwtService(jwtConfig);
    }

    @Test
    void testGenerateAndValidateAccessTokenContract() {
        String email = "Test@Example.com ";
        UUID userId = UUID.randomUUID();
        String role = "ROLE_USER";

        String token = jwtService.generateAccessToken(email, userId, role);
        assertNotNull(token);

        JwtService.AccessTokenValidationResult result = jwtService.parseAndValidateAccessToken(token);
        assertEquals(JwtService.TokenValidationResult.VALID, result.status());
        assertNotNull(result.claims());
        assertEquals("test@example.com", result.claims().email());
        assertEquals(userId, result.claims().userId());
        assertEquals(role, result.claims().role());
        assertNotNull(result.claims().jti());
        assertDoesNotThrow(() -> UUID.fromString(result.claims().jti()));
        assertNotNull(result.claims().issuedAt());
        assertNotNull(result.claims().expiration());

        Claims rawClaims = Jwts.parser()
                .verifyWith(jwtConfig.getSecretKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
        assertEquals(JwtService.ISSUER, rawClaims.getIssuer());
        assertTrue(rawClaims.getAudience().contains(JwtService.ACCESS_AUDIENCE));
        assertEquals("ACCESS", rawClaims.get("token_type", String.class));
        assertEquals(userId.toString(), rawClaims.get("userId", String.class));
        assertEquals(role, rawClaims.get("role", String.class));
    }

    @Test
    void testGenerateAndValidateRefreshTokenContract() {
        String email = "Refresh@Example.com";

        String refreshToken = jwtService.generateRefreshToken(email);
        assertNotNull(refreshToken);

        JwtService.RefreshTokenValidationResult refreshResult = jwtService.parseAndValidateRefreshToken(refreshToken);
        assertEquals(JwtService.TokenValidationResult.VALID, refreshResult.status());
        assertNotNull(refreshResult.claims());
        assertEquals("refresh@example.com", refreshResult.claims().email());
        assertDoesNotThrow(() -> UUID.fromString(refreshResult.claims().jti()));

        // Refresh token MUST NOT validate as an access token
        assertEquals(JwtService.TokenValidationResult.INVALID, jwtService.validateToken(refreshToken));
        assertEquals(JwtService.TokenValidationResult.INVALID,
                jwtService.parseAndValidateAccessToken(refreshToken).status());
    }

    @Test
    void testAccessTokenRejectedAsRefreshToken() {
        String accessToken = jwtService.generateAccessToken("user@example.com", UUID.randomUUID(), "ROLE_USER");
        assertEquals(JwtService.TokenValidationResult.INVALID, jwtService.validateRefreshToken(accessToken));
    }

    @Test
    void testExpiredAccessTokenDetected() {
        JwtConfig expiredConfig = new JwtConfig();
        expiredConfig.setSecret(jwtConfig.getSecret());
        expiredConfig.setAccessTokenExpiration(-10);
        JwtService expiredJwtService = new JwtService(expiredConfig);

        String expiredToken = expiredJwtService.generateAccessToken("user@example.com", UUID.randomUUID(), "ROLE_USER");
        assertEquals(JwtService.TokenValidationResult.EXPIRED, jwtService.validateToken(expiredToken));
    }

    @Test
    void testMalformedOrMissingClaimsRejected() {
        assertEquals(JwtService.TokenValidationResult.INVALID, jwtService.validateToken("invalid.token.structure"));
        assertEquals(JwtService.TokenValidationResult.INVALID, jwtService.validateToken(" "));

        // Token missing userId or invalid userId UUID
        String badUserIdToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtService.ISSUER)
                .audience().add(JwtService.ACCESS_AUDIENCE).and()
                .claim("token_type", "ACCESS")
                .claim("userId", "not-a-uuid")
                .claim("role", "ROLE_USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(jwtConfig.getSecretKey())
                .compact();
        assertEquals(JwtService.TokenValidationResult.INVALID, jwtService.validateToken(badUserIdToken));

        // Token missing exp claim
        String noExpToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtService.ISSUER)
                .audience().add(JwtService.ACCESS_AUDIENCE).and()
                .claim("token_type", "ACCESS")
                .claim("userId", UUID.randomUUID().toString())
                .claim("role", "ROLE_USER")
                .issuedAt(new Date())
                .signWith(jwtConfig.getSecretKey())
                .compact();
        assertEquals(JwtService.TokenValidationResult.INVALID, jwtService.validateToken(noExpToken));
    }

    @Test
    void testJwtConfigRejectsShortOrBlankSecret() {
        JwtConfig bad = new JwtConfig();
        bad.setSecret("short");
        assertThrows(IllegalStateException.class, bad::validate);

        JwtConfig blank = new JwtConfig();
        blank.setSecret("   ");
        assertThrows(IllegalStateException.class, blank::validate);
    }
}
