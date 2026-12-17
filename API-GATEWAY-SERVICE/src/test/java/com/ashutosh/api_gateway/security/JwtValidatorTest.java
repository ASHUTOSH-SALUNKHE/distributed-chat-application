package com.ashutosh.api_gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtValidatorTest {

    private static final String TEST_SECRET = "7f4e9b2c8d1a6f3e5b0c9d8a7e6f5c4b3a2d1e0f9a8b7c6d5e4f3a2b1c0d9e8f";
    private JwtValidator jwtValidator;
    private SecretKey secretKey;

    @BeforeEach
    void setUp() {
        jwtValidator = new JwtValidator();
        ReflectionTestUtils.setField(jwtValidator, "secret", TEST_SECRET);
        jwtValidator.init();
        secretKey = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
    }

    private String buildValidToken(String email, UUID userId, String role) {
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(email)
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, userId.toString())
                .claim(JwtValidator.CLAIM_ROLE, role)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();
    }

    @Test
    @DisplayName("@PostConstruct rejects blank secret")
    void initRejectsBlankSecret() {
        JwtValidator validator = new JwtValidator();
        ReflectionTestUtils.setField(validator, "secret", "   ");
        assertThrows(IllegalStateException.class, validator::init);
    }

    @Test
    @DisplayName("@PostConstruct rejects short secret (< 32 UTF-8 bytes)")
    void initRejectsShortSecret() {
        JwtValidator validator = new JwtValidator();
        ReflectionTestUtils.setField(validator, "secret", "short-secret-under-32-bytes");
        assertThrows(IllegalStateException.class, validator::init);
    }

    @Test
    @DisplayName("Valid JWT meeting full contract is verified successfully")
    void validTokenPasses() {
        UUID userId = UUID.randomUUID();
        String jti = UUID.randomUUID().toString();
        Date issuedAt = new Date((System.currentTimeMillis() / 1000) * 1000);

        String token = Jwts.builder()
                .id(jti)
                .subject("alice@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, userId.toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(issuedAt)
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertTrue(result.isValid());
        assertEquals(JwtValidator.ValidationStatus.VALID, result.status());
        assertEquals("alice@example.com", result.getEmail());
        assertEquals(userId.toString(), result.getUserId());
        assertEquals("ROLE_USER", result.getRole());
        assertEquals(jti, result.getJti());
        assertEquals(issuedAt.getTime(), result.getIssuedAtMillis());
    }

    @Test
    @DisplayName("Token with array aud containing chat-platform passes")
    void multiAudienceTokenPasses() {
        UUID userId = UUID.randomUUID();
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("alice@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .claim("aud", List.of("mobile-client", JwtValidator.EXPECTED_AUDIENCE))
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, userId.toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_ADMIN")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertTrue(result.isValid());
        assertEquals("ROLE_ADMIN", result.getRole());
    }

    @Test
    @DisplayName("Expired token returns EXPIRED and null claims/role")
    void expiredTokenReturnsExpired() {
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("expired@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(secretKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertFalse(result.isValid());
        assertEquals(JwtValidator.ValidationStatus.EXPIRED, result.status());
        assertNull(result.claims());
        assertNull(result.getRole());
    }

    @Test
    @DisplayName("Token missing exp claim returns INVALID (not EXPIRED)")
    void missingExpirationReturnsInvalid() {
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("noexp@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date())
                .signWith(secretKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertFalse(result.isValid());
        assertEquals(JwtValidator.ValidationStatus.INVALID, result.status());
        assertNull(result.getRole());
    }

    @Test
    @DisplayName("Token signed with wrong secret returns INVALID")
    void tamperedSignatureReturnsInvalid() {
        SecretKey wrongKey = Keys.hmacShaKeyFor("differentSecretKeyMustBe32BytesOrLongerForHmacSha256!".getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("hacker@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(wrongKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertFalse(result.isValid());
        assertEquals(JwtValidator.ValidationStatus.INVALID, result.status());
        assertNull(result.getRole());
    }

    @Test
    @DisplayName("Token with wrong issuer returns INVALID")
    void wrongIssuerReturnsInvalid() {
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer("auth-service")
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertFalse(result.isValid());
        assertEquals(JwtValidator.ValidationStatus.INVALID, result.status());
    }

    @Test
    @DisplayName("Token with wrong or missing audience returns INVALID")
    void wrongAudienceReturnsInvalid() {
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add("wrong-audience").and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        JwtValidator.ValidationResult result = jwtValidator.validate(token);

        assertFalse(result.isValid());
        assertEquals(JwtValidator.ValidationStatus.INVALID, result.status());
    }

    @Test
    @DisplayName("Refresh token or missing token_type is rejected as INVALID")
    void refreshTokenOrMissingTokenTypeRejected() {
        String refreshToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, "REFRESH")
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        String missingTypeToken = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(refreshToken).status());
        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(missingTypeToken).status());
    }

    @Test
    @DisplayName("Token missing jti, sub, valid UUID userId, or role returns INVALID")
    void missingRequiredClaimsRejected() {
        String missingJti = Jwts.builder()
                .subject("user@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        String missingSub = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        String invalidUuidUserId = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, "not-a-uuid")
                .claim(JwtValidator.CLAIM_ROLE, "ROLE_USER")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        String missingRole = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject("user@example.com")
                .issuer(JwtValidator.EXPECTED_ISSUER)
                .audience().add(JwtValidator.EXPECTED_AUDIENCE).and()
                .claim(JwtValidator.CLAIM_TOKEN_TYPE, JwtValidator.EXPECTED_TOKEN_TYPE)
                .claim(JwtValidator.CLAIM_USER_ID, UUID.randomUUID().toString())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(secretKey)
                .compact();

        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(missingJti).status());
        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(missingSub).status());
        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(invalidUuidUserId).status());
        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(missingRole).status());
        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate("").status());
        assertEquals(JwtValidator.ValidationStatus.INVALID, jwtValidator.validate(null).status());
    }

    @Test
    @DisplayName("ValidationResult with null claims returns null for role and all claims")
    void nullClaimsReturnsNullForRole() {
        JwtValidator.ValidationResult invalid = new JwtValidator.ValidationResult(
                JwtValidator.ValidationStatus.INVALID, null, "invalid");

        assertNull(invalid.getRole());
        assertNull(invalid.getUserId());
        assertNull(invalid.getEmail());
        assertNull(invalid.getJti());
        assertNull(invalid.getIssuedAtMillis());
    }

    @Test
    @DisplayName("Valid token builder helper smoke check")
    void helperBuildsValidToken() {
        String token = buildValidToken("bob@example.com", UUID.randomUUID(), "ROLE_USER");
        assertTrue(jwtValidator.validate(token).isValid());
    }
}
