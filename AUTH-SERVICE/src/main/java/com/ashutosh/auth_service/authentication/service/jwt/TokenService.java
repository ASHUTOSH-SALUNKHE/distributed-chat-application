package com.ashutosh.auth_service.authentication.service.jwt;

import com.ashutosh.auth_service.authentication.dto.AuthTokenDto;
import com.ashutosh.auth_service.authentication.entity.User;
import com.ashutosh.auth_service.authentication.repository.UserRepository;
import com.ashutosh.auth_service.authentication.service.auth.CustomUserDetailsService;
import com.ashutosh.auth_service.authentication.util.HashUtil;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class TokenService {

    private static final String ROTATED_PREFIX = "ROTATED:";

    private final CustomUserDetailsService customUserDetailsService;
    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;

    @Value("${cookie.secure:false}")
    private boolean cookieSecure;

    @Value("${cookie.sameSite:Lax}")
    private String cookieSameSite;

    private String resolveRole(String email) {
        UserDetails userDetails = customUserDetailsService.loadUserByUsername(email);
        return userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .findFirst()
                .orElse("ROLE_USER");
    }

    private String normalizeRole(String rawRole) {
        if (rawRole == null || rawRole.isBlank()) {
            return "ROLE_USER";
        }
        String trimmed = rawRole.trim();
        return trimmed.startsWith("ROLE_") ? trimmed : "ROLE_" + trimmed;
    }

    private String userSessionsKey(UUID userId) {
        return "user_sessions:" + userId.toString();
    }

    private String blacklistKey(String jti) {
        return "blacklist:jti:" + jti;
    }

    private String revokedUserKey(UUID userId) {
        return "revoked:user:" + userId.toString();
    }

    public void blacklistAccessToken(String authHeader) {
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return;
        }
        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            return;
        }

        JwtService.AccessTokenValidationResult result = jwtService.parseAndValidateAccessToken(token);
        if (result.status() == JwtService.TokenValidationResult.VALID && result.claims() != null) {
            long remainingMillis = result.claims().expiration().getTime() - System.currentTimeMillis();
            long ttlSeconds = Math.max(1L, (remainingMillis + 999L) / 1000L);
            stringRedisTemplate.opsForValue().set(
                    blacklistKey(result.claims().jti()),
                    "1",
                    Duration.ofSeconds(ttlSeconds)
            );
            log.debug("Blacklisted access token jti={} for {}s", result.claims().jti(), ttlSeconds);
        }
    }

    public void revokeAllUserAccessTokens(UUID userId) {
        if (userId == null) {
            return;
        }
        long ttlSeconds = Math.max(1L, jwtService.getJwtConfig().getAccessTokenExpiration());
        stringRedisTemplate.opsForValue().set(
                revokedUserKey(userId),
                String.valueOf(System.currentTimeMillis()),
                Duration.ofSeconds(ttlSeconds)
        );
        log.info("Revoked all access tokens for userId={} (TTL={}s)", userId, ttlSeconds);
    }

    public boolean isTokenRevoked(String jti, UUID userId, long issuedAtMillis) {
        if (jti == null || jti.isBlank() || userId == null) {
            return true;
        }
        List<String> values = stringRedisTemplate.opsForValue()
                .multiGet(List.of(blacklistKey(jti), revokedUserKey(userId)));
        if (values == null || values.size() < 2) {
            return false;
        }

        String blacklisted = values.get(0);
        if (blacklisted != null) {
            return true;
        }

        String revokedAtStr = values.get(1);
        if (revokedAtStr != null) {
            try {
                long revokedAtMillis = Long.parseLong(revokedAtStr.trim());
                return issuedAtMillis <= revokedAtMillis;
            } catch (NumberFormatException ex) {
                log.warn("Invalid revoked timestamp for userId={}: {}", userId, revokedAtStr);
                return true;
            }
        }

        return false;
    }

    /**
     * Evicts all sessions for the given user from Redis.
     */
    public void evictUserSessions(UUID userId) {
        if (userId == null) {
            return;
        }
        String indexKey = userSessionsKey(userId);
        Set<String> existingSessionIds = stringRedisTemplate.opsForSet().members(indexKey);

        if (existingSessionIds == null || existingSessionIds.isEmpty()) {
            return;
        }

        log.info("[Session Cleanup] Evicting {} stale session(s) for userId={}", existingSessionIds.size(), userId);

        for (String oldSessionId : existingSessionIds) {
            String oldSessionKey = "session:" + oldSessionId;
            String oldSessionJson = stringRedisTemplate.opsForValue().get(oldSessionKey);

            if (oldSessionJson != null) {
                try {
                    SessionData oldSession = objectMapper.readValue(oldSessionJson, SessionData.class);
                    String currentRefreshKey = oldSession.getRefreshToken() != null
                            ? "refresh:" + oldSession.getRefreshToken()
                            : null;
                    String previousRefreshKey = oldSession.getPreviousToken() != null
                            ? "refresh:" + oldSession.getPreviousToken()
                            : null;

                    stringRedisTemplate.executePipelined((RedisConnection connection) -> {
                        connection.keyCommands().del(oldSessionKey.getBytes(StandardCharsets.UTF_8));
                        if (currentRefreshKey != null) {
                            connection.keyCommands().del(currentRefreshKey.getBytes(StandardCharsets.UTF_8));
                        }
                        if (previousRefreshKey != null) {
                            connection.keyCommands().del(previousRefreshKey.getBytes(StandardCharsets.UTF_8));
                        }
                        return null;
                    });
                } catch (JacksonException e) {
                    log.warn("[Session Cleanup] Could not deserialize session {} for userId={}, deleting raw key",
                            oldSessionId, userId);
                    stringRedisTemplate.delete(oldSessionKey);
                }
            } else {
                stringRedisTemplate.delete(oldSessionKey);
            }
        }

        stringRedisTemplate.delete(indexKey);
    }

    public AuthTokenDto issueTokens(String email, UUID userId, HttpServletResponse response) {
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        String role = resolveRole(normalizedEmail);

        evictUserSessions(userId);

        String sessionId = UUID.randomUUID().toString();
        String refreshToken = jwtService.generateRefreshToken(normalizedEmail);
        String accessToken = jwtService.generateAccessToken(normalizedEmail, userId, role);

        String refreshTokenHash = HashUtil.sha256(refreshToken);

        long now = System.currentTimeMillis();
        long sevenDays = TimeUnit.DAYS.toMillis(7);
        long thirtyDays = TimeUnit.DAYS.toMillis(30);

        SessionData session = new SessionData(
                userId,
                refreshTokenHash,
                null,
                role,
                now,
                now,
                now + sevenDays,
                now + thirtyDays);

        try {
            String sessionJson = objectMapper.writeValueAsString(session);
            String indexKey = userSessionsKey(userId);
            String sessionKey = "session:" + sessionId;
            String refreshKey = "refresh:" + refreshTokenHash;

            stringRedisTemplate.executePipelined((RedisConnection connection) -> {
                connection.stringCommands().setEx(
                        sessionKey.getBytes(StandardCharsets.UTF_8),
                        TimeUnit.DAYS.toSeconds(30),
                        sessionJson.getBytes(StandardCharsets.UTF_8));
                connection.stringCommands().setEx(
                        refreshKey.getBytes(StandardCharsets.UTF_8),
                        TimeUnit.DAYS.toSeconds(7),
                        sessionId.getBytes(StandardCharsets.UTF_8));
                connection.setCommands().sAdd(
                        indexKey.getBytes(StandardCharsets.UTF_8),
                        sessionId.getBytes(StandardCharsets.UTF_8));
                connection.keyCommands().expire(
                        indexKey.getBytes(StandardCharsets.UTF_8),
                        TimeUnit.DAYS.toSeconds(30));
                return null;
            });
        } catch (JacksonException e) {
            throw new RuntimeException("Failed to serialize session data", e);
        }

        addAuthCookies(response, sessionId, refreshToken,
                TimeUnit.DAYS.toSeconds(30), TimeUnit.DAYS.toSeconds(7));

        return new AuthTokenDto(accessToken, userId);
    }

    public AuthTokenDto rotateRefreshToken(String refreshToken, String sessionId, HttpServletResponse response) {

        // 1. Validate JWT refresh token strictly (signature, expiry, aud=chat-auth-refresh, token_type=REFRESH)
        JwtService.RefreshTokenValidationResult tokenResult = jwtService.parseAndValidateRefreshToken(refreshToken);
        if (tokenResult.status() != JwtService.TokenValidationResult.VALID || tokenResult.claims() == null) {
            log.warn("Invalid or expired refresh token");
            throw new RuntimeException("Token refresh failed");
        }
        String tokenEmail = tokenResult.claims().email();

        // 2. Reverse-lookup binding & reuse detection
        String incomingHash = HashUtil.sha256(refreshToken);
        String refreshLookupKey = "refresh:" + incomingHash;
        String mappedValue = stringRedisTemplate.opsForValue().get(refreshLookupKey);

        if (mappedValue == null) {
            log.warn("Refresh token not recognized in reverse lookup");
            throw new RuntimeException("Token refresh failed");
        }

        if (mappedValue.startsWith(ROTATED_PREFIX)) {
            String rotatedSessionId = mappedValue.substring(ROTATED_PREFIX.length());
            UUID compromisedUserId = resolveUserIdForReuse(rotatedSessionId, tokenEmail);
            if (compromisedUserId != null) {
                evictUserSessions(compromisedUserId);
                revokeAllUserAccessTokens(compromisedUserId);
            }
            stringRedisTemplate.delete(refreshLookupKey);
            log.warn("Refresh token reuse detected for rotated session={} userId={}", rotatedSessionId, compromisedUserId);
            throw new SecurityException("Token reuse detected");
        }

        if (!sessionId.equals(mappedValue)) {
            log.warn("Refresh token/session mismatch");
            throw new RuntimeException("Token refresh failed");
        }

        // 3. Load session from Redis
        String sessionKey = "session:" + sessionId;
        String sessionJson = stringRedisTemplate.opsForValue().get(sessionKey);

        if (sessionJson == null) {
            log.warn("Session not found or expired: {}", sessionId);
            throw new RuntimeException("Token refresh failed");
        }

        SessionData session;
        try {
            session = objectMapper.readValue(sessionJson, SessionData.class);
        } catch (JacksonException e) {
            log.error("Failed to deserialize session data", e);
            throw new RuntimeException("Token refresh failed", e);
        }

        long now = System.currentTimeMillis();

        // 4. Absolute session expiry (30 days hard limit)
        if (session.getMaxExpiresAt() <= now) {
            deleteSessionAndIndex(session, sessionId);
            log.warn("Maximum session lifetime reached for session: {}", sessionId);
            throw new RuntimeException("Token refresh failed");
        }

        // 4b. Idle expiry check
        if (session.getExpiresAt() <= now) {
            deleteSessionAndIndex(session, sessionId);
            log.warn("Session idle timeout for session: {}", sessionId);
            throw new RuntimeException("Token refresh failed");
        }

        // 5. Validate refresh token ownership (hash match)
        if (!incomingHash.equals(session.getRefreshToken())) {
            if (incomingHash.equals(session.getPreviousToken())) {
                evictUserSessions(session.getUserId());
                revokeAllUserAccessTokens(session.getUserId());
                log.warn("Refresh token reuse detected via previousToken. Sessions revoked for userId={}", session.getUserId());
                throw new SecurityException("Token reuse detected");
            }
            log.warn("Invalid refresh token for this session");
            throw new RuntimeException("Token refresh failed");
        }

        // 6. Re-verify User in PostgreSQL: reject if missing or inactive, refresh role
        User user = userRepository.findById(session.getUserId()).orElse(null);
        if (user == null || !Boolean.TRUE.equals(user.getIsActive())) {
            evictUserSessions(session.getUserId());
            revokeAllUserAccessTokens(session.getUserId());
            log.warn("Refresh rejected — user missing or inactive: userId={}", session.getUserId());
            throw new IllegalStateException("User account is inactive or no longer exists");
        }

        String role = normalizeRole(user.getRole());
        String dbEmail = user.getEmail().trim().toLowerCase(Locale.ROOT);
        session.setRole(role);

        // 7. Generate new tokens
        String newRefreshToken = jwtService.generateRefreshToken(dbEmail);
        String newAccessToken = jwtService.generateAccessToken(dbEmail, session.getUserId(), role);
        String newRefreshHash = HashUtil.sha256(newRefreshToken);

        // 8. Rotate tokens in session
        session.setPreviousToken(session.getRefreshToken());
        session.setRefreshToken(newRefreshHash);
        session.setLastUsedAt(now);
        session.setExpiresAt(Math.min(now + TimeUnit.DAYS.toMillis(7), session.getMaxExpiresAt()));

        // 9. Compute safe TTLs (never 0, refreshKeyNew capped at remaining maxExpiresAt)
        long ttlSeconds = Math.max(1L, (session.getMaxExpiresAt() - now) / 1000L);
        long refreshTtlSeconds = Math.min(TimeUnit.DAYS.toSeconds(7), ttlSeconds);

        Long oldRemainingTtl = stringRedisTemplate.getExpire(refreshLookupKey, TimeUnit.SECONDS);
        long rotatedMarkerTtl = (oldRemainingTtl != null && oldRemainingTtl > 0)
                ? Math.min(oldRemainingTtl, ttlSeconds)
                : refreshTtlSeconds;
        rotatedMarkerTtl = Math.max(1L, rotatedMarkerTtl);

        String updatedSessionJson;
        try {
            updatedSessionJson = objectMapper.writeValueAsString(session);
        } catch (JacksonException e) {
            log.error("Failed to serialize session data", e);
            throw new RuntimeException("Token refresh failed", e);
        }

        final String indexKey = userSessionsKey(session.getUserId());
        final long finalRotatedTtl = rotatedMarkerTtl;

        stringRedisTemplate.executePipelined((RedisConnection connection) -> {
            byte[] refreshKeyOld = refreshLookupKey.getBytes(StandardCharsets.UTF_8);
            byte[] refreshKeyNew = ("refresh:" + newRefreshHash).getBytes(StandardCharsets.UTF_8);
            byte[] sessKey = sessionKey.getBytes(StandardCharsets.UTF_8);

            // Store ROTATED:<sessionId> marker instead of deleting so reuse is detected
            connection.stringCommands().setEx(
                    refreshKeyOld,
                    finalRotatedTtl,
                    (ROTATED_PREFIX + sessionId).getBytes(StandardCharsets.UTF_8));
            connection.stringCommands().setEx(
                    refreshKeyNew,
                    refreshTtlSeconds,
                    sessionId.getBytes(StandardCharsets.UTF_8));
            connection.stringCommands().setEx(
                    sessKey,
                    ttlSeconds,
                    updatedSessionJson.getBytes(StandardCharsets.UTF_8));
            connection.keyCommands().expire(indexKey.getBytes(StandardCharsets.UTF_8), ttlSeconds);
            return null;
        });

        // 10. Set updated cookies
        addAuthCookies(response, sessionId, newRefreshToken, ttlSeconds, refreshTtlSeconds);

        return new AuthTokenDto(newAccessToken, session.getUserId());
    }

    public void clearTokens(String refreshToken, String sessionId, HttpServletResponse response) {
        String effectiveSessionId = (sessionId != null && !sessionId.isBlank()) ? sessionId : null;
        String incomingRefreshHash = (refreshToken != null && !refreshToken.isBlank())
                ? HashUtil.sha256(refreshToken)
                : null;

        if (effectiveSessionId == null && incomingRefreshHash != null) {
            String mapped = stringRedisTemplate.opsForValue().get("refresh:" + incomingRefreshHash);
            if (mapped != null && !mapped.isBlank()) {
                effectiveSessionId = mapped.startsWith(ROTATED_PREFIX)
                        ? mapped.substring(ROTATED_PREFIX.length())
                        : mapped;
            }
        }

        UUID userId = null;
        String sessionCurrentHash = null;
        String sessionPreviousHash = null;

        if (effectiveSessionId != null) {
            String sessionJson = stringRedisTemplate.opsForValue().get("session:" + effectiveSessionId);
            if (sessionJson != null) {
                try {
                    SessionData session = objectMapper.readValue(sessionJson, SessionData.class);
                    userId = session.getUserId();
                    sessionCurrentHash = session.getRefreshToken();
                    sessionPreviousHash = session.getPreviousToken();
                } catch (JacksonException e) {
                    log.warn("[Logout] Could not deserialize session {} during logout", effectiveSessionId);
                }
            }
        }

        final String finalSessionId = effectiveSessionId;
        final UUID finalUserId = userId;
        final String finalIncomingHash = incomingRefreshHash;
        final String finalCurrentHash = sessionCurrentHash;
        final String finalPreviousHash = sessionPreviousHash;

        stringRedisTemplate.executePipelined((RedisConnection connection) -> {
            if (finalSessionId != null) {
                connection.keyCommands().del(("session:" + finalSessionId).getBytes(StandardCharsets.UTF_8));
                if (finalUserId != null) {
                    connection.setCommands().sRem(
                            userSessionsKey(finalUserId).getBytes(StandardCharsets.UTF_8),
                            finalSessionId.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (finalIncomingHash != null) {
                connection.keyCommands().del(("refresh:" + finalIncomingHash).getBytes(StandardCharsets.UTF_8));
            }
            if (finalCurrentHash != null && !finalCurrentHash.equals(finalIncomingHash)) {
                connection.keyCommands().del(("refresh:" + finalCurrentHash).getBytes(StandardCharsets.UTF_8));
            }
            if (finalPreviousHash != null && !finalPreviousHash.equals(finalIncomingHash)) {
                connection.keyCommands().del(("refresh:" + finalPreviousHash).getBytes(StandardCharsets.UTF_8));
            }
            return null;
        });

        clearAuthCookies(response);
    }

    public void clearAuthCookies(HttpServletResponse response) {
        ResponseCookie clearSession = ResponseCookie.from("sessionId", "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .maxAge(0)
                .sameSite(cookieSameSite)
                .build();

        ResponseCookie clearRefresh = ResponseCookie.from("refreshToken", "")
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .maxAge(0)
                .sameSite(cookieSameSite)
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, clearSession.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, clearRefresh.toString());
    }

    private void addAuthCookies(
            HttpServletResponse response,
            String sessionId,
            String refreshToken,
            long sessionMaxAgeSeconds,
            long refreshMaxAgeSeconds) {
        ResponseCookie sessionCookie = ResponseCookie.from("sessionId", sessionId)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .maxAge(sessionMaxAgeSeconds)
                .sameSite(cookieSameSite)
                .build();

        ResponseCookie refreshCookie = ResponseCookie.from("refreshToken", refreshToken)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .maxAge(refreshMaxAgeSeconds)
                .sameSite(cookieSameSite)
                .build();

        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.toString());
        response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.toString());
    }

    private void deleteSessionAndIndex(SessionData session, String sessionId) {
        stringRedisTemplate.executePipelined((RedisConnection connection) -> {
            connection.keyCommands().del(("session:" + sessionId).getBytes(StandardCharsets.UTF_8));
            if (session.getRefreshToken() != null) {
                connection.keyCommands().del(("refresh:" + session.getRefreshToken()).getBytes(StandardCharsets.UTF_8));
            }
            if (session.getPreviousToken() != null) {
                connection.keyCommands().del(("refresh:" + session.getPreviousToken()).getBytes(StandardCharsets.UTF_8));
            }
            if (session.getUserId() != null) {
                connection.setCommands().sRem(
                        userSessionsKey(session.getUserId()).getBytes(StandardCharsets.UTF_8),
                        sessionId.getBytes(StandardCharsets.UTF_8));
            }
            return null;
        });
    }

    private UUID resolveUserIdForReuse(String rotatedSessionId, String tokenEmail) {
        if (rotatedSessionId != null && !rotatedSessionId.isBlank()) {
            String sessionJson = stringRedisTemplate.opsForValue().get("session:" + rotatedSessionId);
            if (sessionJson != null) {
                try {
                    SessionData session = objectMapper.readValue(sessionJson, SessionData.class);
                    if (session.getUserId() != null) {
                        return session.getUserId();
                    }
                } catch (JacksonException e) {
                    log.warn("Could not deserialize rotated session {} during reuse detection", rotatedSessionId);
                }
            }
        }
        return userRepository.findIdByEmail(tokenEmail).orElse(null);
    }
}
