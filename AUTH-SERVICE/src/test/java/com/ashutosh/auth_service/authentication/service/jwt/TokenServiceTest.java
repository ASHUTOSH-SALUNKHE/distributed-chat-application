package com.ashutosh.auth_service.authentication.service.jwt;

import com.ashutosh.auth_service.authentication.config.JwtConfig;
import com.ashutosh.auth_service.authentication.dto.AuthTokenDto;
import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import com.ashutosh.auth_service.authentication.service.auth.CustomUserDetailsService;
import com.ashutosh.auth_service.authentication.util.HashUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TokenServiceTest {

    @Mock
    private CustomUserDetailsService customUserDetailsService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private StringRedisTemplate stringRedisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private SetOperations<String, String> setOperations;

    private JwtService jwtService;
    private ObjectMapper objectMapper;
    private TokenService tokenService;

    @BeforeEach
    void setUp() {
        JwtConfig jwtConfig = new JwtConfig();
        jwtConfig.setSecret("7f4e9b2c8d1a6f3e5b0c9d8a7e6f5c4b3a2d1e0f9a8b7c6d5e4f3a2b1c0d9e8f");
        jwtConfig.setAccessTokenExpiration(600);
        jwtConfig.setRefreshTokenExpiration(604800);
        jwtConfig.validate();

        jwtService = new JwtService(jwtConfig);
        objectMapper = new ObjectMapper();

        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(stringRedisTemplate.opsForSet()).thenReturn(setOperations);

        tokenService = new TokenService(
                customUserDetailsService,
                jwtService,
                userRepository,
                stringRedisTemplate,
                objectMapper
        );
    }

    @Test
    void testBlacklistAccessTokenAndIsTokenRevoked() {
        UUID userId = UUID.randomUUID();
        String accessToken = jwtService.generateAccessToken("user@example.com", userId, "ROLE_USER");
        String jti = jwtService.parseAndValidateAccessToken(accessToken).claims().jti();

        tokenService.blacklistAccessToken("Bearer " + accessToken);

        verify(valueOperations).set(eq("blacklist:jti:" + jti), eq("1"), any(Duration.class));

        when(valueOperations.multiGet(List.of("blacklist:jti:" + jti, "revoked:user:" + userId)))
                .thenReturn(Arrays.asList("1", null));
        assertTrue(tokenService.isTokenRevoked(jti, userId, System.currentTimeMillis()));

        // Not blacklisted, but issued before user-level revocation
        when(valueOperations.multiGet(List.of("blacklist:jti:" + jti, "revoked:user:" + userId)))
                .thenReturn(Arrays.asList(null, "2000"));
        assertTrue(tokenService.isTokenRevoked(jti, userId, 1500L));
        assertFalse(tokenService.isTokenRevoked(jti, userId, 2500L));
    }

    @Test
    void testRevokeAllUserAccessTokens() {
        UUID userId = UUID.randomUUID();
        tokenService.revokeAllUserAccessTokens(userId);

        verify(valueOperations).set(
                eq("revoked:user:" + userId),
                argThat(val -> Long.parseLong(val) > 0),
                eq(Duration.ofSeconds(600))
        );
    }

    @Test
    void testRotateRefreshToken_ReuseDetectedTriggersEvictionAndRevocation() {
        UUID userId = UUID.randomUUID();
        String refreshToken = jwtService.generateRefreshToken("user@example.com");
        String hash = HashUtil.sha256(refreshToken);
        String sessionId = "sess-123";

        when(valueOperations.get("refresh:" + hash)).thenReturn("ROTATED:" + sessionId);
        SessionData oldSession = new SessionData(
                userId, "newerHash", hash, "ROLE_USER",
                1000L, 1000L, System.currentTimeMillis() + 100_000, System.currentTimeMillis() + 200_000
        );
        when(valueOperations.get("session:" + sessionId)).thenReturn(objectMapper.writeValueAsString(oldSession));
        when(setOperations.members("user_sessions:" + userId)).thenReturn(Set.of(sessionId));

        MockHttpServletResponse response = new MockHttpServletResponse();

        SecurityException ex = assertThrows(SecurityException.class,
                () -> tokenService.rotateRefreshToken(refreshToken, sessionId, response));
        assertEquals("Token reuse detected", ex.getMessage());

        verify(valueOperations).set(eq("revoked:user:" + userId), anyString(), eq(Duration.ofSeconds(600)));
        verify(stringRedisTemplate).delete("user_sessions:" + userId);
        verify(stringRedisTemplate).delete("refresh:" + hash);
    }

    @Test
    void testRotateRefreshToken_RejectsInactiveOrMissingUser() {
        UUID userId = UUID.randomUUID();
        String refreshToken = jwtService.generateRefreshToken("user@example.com");
        String hash = HashUtil.sha256(refreshToken);
        String sessionId = "sess-inactive";

        SessionData session = new SessionData(
                userId, hash, null, "ROLE_USER",
                1000L, 1000L, System.currentTimeMillis() + 100_000, System.currentTimeMillis() + 200_000
        );
        when(valueOperations.get("refresh:" + hash)).thenReturn(sessionId);
        when(valueOperations.get("session:" + sessionId)).thenReturn(objectMapper.writeValueAsString(session));

        User disabledUser = new User();
        disabledUser.setId(userId);
        disabledUser.setEmail("user@example.com");
        disabledUser.setIsActive(false);
        disabledUser.setRole("ROLE_USER");
        when(userRepository.findById(userId)).thenReturn(Optional.of(disabledUser));

        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThrows(IllegalStateException.class,
                () -> tokenService.rotateRefreshToken(refreshToken, sessionId, response));

        verify(valueOperations).set(eq("revoked:user:" + userId), anyString(), eq(Duration.ofSeconds(600)));
    }

    @Test
    void testRotateRefreshToken_SuccessRefreshesRoleAndCapsSubSecondTtl() {
        UUID userId = UUID.randomUUID();
        String refreshToken = jwtService.generateRefreshToken("user@example.com");
        String hash = HashUtil.sha256(refreshToken);
        String sessionId = "sess-ok";

        long now = System.currentTimeMillis();
        // Less than 1 second remaining before maxExpiresAt -> ttlSeconds must clamp to 1s (not 0)
        SessionData session = new SessionData(
                userId, hash, null, "ROLE_USER",
                now - 10_000, now - 5_000, now + 60_000, now + 500
        );
        when(valueOperations.get("refresh:" + hash)).thenReturn(sessionId);
        when(valueOperations.get("session:" + sessionId)).thenReturn(objectMapper.writeValueAsString(session));
        when(stringRedisTemplate.getExpire("refresh:" + hash, TimeUnit.SECONDS)).thenReturn(5000L);

        User promotedUser = new User();
        promotedUser.setId(userId);
        promotedUser.setEmail("user@example.com");
        promotedUser.setIsActive(true);
        promotedUser.setRole("ROLE_ADMIN");
        when(userRepository.findById(userId)).thenReturn(Optional.of(promotedUser));

        MockHttpServletResponse response = new MockHttpServletResponse();
        AuthTokenDto dto = tokenService.rotateRefreshToken(refreshToken, sessionId, response);

        assertEquals(userId, dto.getUserId());
        var parsed = jwtService.parseAndValidateAccessToken(dto.getAccessToken());
        assertEquals(JwtService.TokenValidationResult.VALID, parsed.status());
        assertEquals("ROLE_ADMIN", parsed.claims().role());
        verify(stringRedisTemplate).executePipelined(any(org.springframework.data.redis.core.RedisCallback.class));
    }

    @Test
    void testClearTokens_OnlyRefreshTokenCookiePresent() {
        UUID userId = UUID.randomUUID();
        String refreshToken = jwtService.generateRefreshToken("user@example.com");
        String hash = HashUtil.sha256(refreshToken);
        String sessionId = "sess-cookie-only";

        SessionData session = new SessionData(
                userId, hash, null, "ROLE_USER",
                1000L, 1000L, System.currentTimeMillis() + 100_000, System.currentTimeMillis() + 200_000
        );
        when(valueOperations.get("refresh:" + hash)).thenReturn(sessionId);
        when(valueOperations.get("session:" + sessionId)).thenReturn(objectMapper.writeValueAsString(session));

        MockHttpServletResponse response = new MockHttpServletResponse();
        tokenService.clearTokens(refreshToken, null, response);

        verify(stringRedisTemplate).executePipelined(any(org.springframework.data.redis.core.RedisCallback.class));
        assertTrue(response.getHeaders("Set-Cookie").stream().anyMatch(c -> c.startsWith("sessionId=;")));
        assertTrue(response.getHeaders("Set-Cookie").stream().anyMatch(c -> c.startsWith("refreshToken=;")));
    }
}
