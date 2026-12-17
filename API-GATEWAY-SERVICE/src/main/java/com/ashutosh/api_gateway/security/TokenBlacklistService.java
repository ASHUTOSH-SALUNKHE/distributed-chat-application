package com.ashutosh.api_gateway.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Reactive Redis token revocation check supporting per-token JTI blacklisting
 * and per-user revocation-timestamp invalidation without blocking Netty event loops.
 */
@Slf4j
@Service
public class TokenBlacklistService {

    public static final String JTI_BLACKLIST_PREFIX = "blacklist:jti:";
    public static final String USER_REVOKED_PREFIX = "revoked:user:";

    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;

    @Value("${security.blacklist.enabled:true}")
    private boolean enabled = true;

    @Value("${security.blacklist.fail-closed:true}")
    private boolean failClosed = true;

    public TokenBlacklistService(ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    /**
     * Checks reactively whether a token has been revoked either by JTI blacklist
     * or by a user-level revocation timestamp later than the token's issuedAt time.
     */
    public Mono<Boolean> isRevoked(String jti, String userId, Long issuedAtMillis) {
        if (!enabled) {
            return Mono.just(false);
        }
        if (jti == null || jti.isBlank() || userId == null || userId.isBlank()) {
            return Mono.just(true);
        }

        ReactiveStringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            log.warn("[TokenBlacklistService] ReactiveStringRedisTemplate unavailable; failClosed={}", failClosed);
            return Mono.just(failClosed);
        }

        String jtiKey = JTI_BLACKLIST_PREFIX + jti;
        String userKey = USER_REVOKED_PREFIX + userId;

        Mono<Boolean> jtiRevoked = redisTemplate.hasKey(jtiKey)
                .defaultIfEmpty(false)
                .onErrorResume(ex -> {
                    log.error("[TokenBlacklistService] Redis error checking key={}: {}", jtiKey, ex.getMessage());
                    return Mono.just(failClosed);
                });

        Mono<Boolean> userRevoked = redisTemplate.opsForValue().get(userKey)
                .map(revokedAtRaw -> isIssuedBeforeRevocation(userId, issuedAtMillis, revokedAtRaw))
                .defaultIfEmpty(false)
                .onErrorResume(ex -> {
                    log.error("[TokenBlacklistService] Redis error checking key={}: {}", userKey, ex.getMessage());
                    return Mono.just(failClosed);
                });

        return Mono.zip(jtiRevoked, userRevoked, (jtiFlag, userFlag) -> jtiFlag || userFlag);
    }

    private boolean isIssuedBeforeRevocation(String userId, Long issuedAtMillis, String revokedAtRaw) {
        if (revokedAtRaw == null || revokedAtRaw.isBlank()) {
            return false;
        }
        try {
            long revokedAtMillis = Long.parseLong(revokedAtRaw.trim());
            if (issuedAtMillis == null) {
                log.warn("[TokenBlacklistService] Token missing iat while user revocation timestamp exists for userId={}", userId);
                return true;
            }
            return issuedAtMillis < revokedAtMillis;
        } catch (NumberFormatException ex) {
            log.error("[TokenBlacklistService] Invalid revocation timestamp '{}' for userId={}; failClosed={}",
                    revokedAtRaw, userId, failClosed);
            return failClosed;
        }
    }
}
