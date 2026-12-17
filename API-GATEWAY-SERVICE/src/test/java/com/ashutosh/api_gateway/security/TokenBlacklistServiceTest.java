package com.ashutosh.api_gateway.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TokenBlacklistServiceTest {

    private ReactiveStringRedisTemplate redisTemplate;
    private ReactiveValueOperations<String, String> valueOps;
    private ObjectProvider<ReactiveStringRedisTemplate> provider;
    private TokenBlacklistService blacklistService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisTemplate = mock(ReactiveStringRedisTemplate.class);
        valueOps = mock(ReactiveValueOperations.class);
        provider = mock(ObjectProvider.class);

        when(provider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        blacklistService = new TokenBlacklistService(provider);
        ReflectionTestUtils.setField(blacklistService, "enabled", true);
        ReflectionTestUtils.setField(blacklistService, "failClosed", true);
    }

    @Test
    @DisplayName("Disabled blacklist returns false without calling Redis")
    void disabledReturnsFalse() {
        ReflectionTestUtils.setField(blacklistService, "enabled", false);

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 1_000L))
                .expectNext(false)
                .verifyComplete();

        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("Blacklisted JTI returns true")
    void blacklistedJtiReturnsTrue() {
        when(redisTemplate.hasKey("blacklist:jti:jti-1")).thenReturn(Mono.just(true));
        when(valueOps.get("revoked:user:user-1")).thenReturn(Mono.empty());

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 5_000L))
                .expectNext(true)
                .verifyComplete();
    }

    @Test
    @DisplayName("Token issued before user revocation timestamp returns true")
    void issuedBeforeUserRevocationReturnsTrue() {
        when(redisTemplate.hasKey("blacklist:jti:jti-1")).thenReturn(Mono.just(false));
        when(valueOps.get("revoked:user:user-1")).thenReturn(Mono.just("10000"));

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 9_999L))
                .expectNext(true)
                .verifyComplete();
    }

    @Test
    @DisplayName("Token issued at or after user revocation timestamp returns false")
    void issuedAtOrAfterUserRevocationReturnsFalse() {
        when(redisTemplate.hasKey("blacklist:jti:jti-1")).thenReturn(Mono.just(false));
        when(valueOps.get("revoked:user:user-1")).thenReturn(Mono.just("10000"));

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 10_000L))
                .expectNext(false)
                .verifyComplete();

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 15_000L))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    @DisplayName("Non-revoked token returns false")
    void nonRevokedReturnsFalse() {
        when(redisTemplate.hasKey("blacklist:jti:jti-1")).thenReturn(Mono.just(false));
        when(valueOps.get("revoked:user:user-1")).thenReturn(Mono.empty());

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 10_000L))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    @DisplayName("Redis error fails closed when failClosed=true and fails open when failClosed=false")
    void redisErrorRespectsFailClosedSetting() {
        when(redisTemplate.hasKey("blacklist:jti:jti-1")).thenReturn(Mono.error(new RuntimeException("Redis down")));
        when(valueOps.get("revoked:user:user-1")).thenReturn(Mono.empty());

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 10_000L))
                .expectNext(true)
                .verifyComplete();

        ReflectionTestUtils.setField(blacklistService, "failClosed", false);

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 10_000L))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    @DisplayName("Unavailable Redis template respects failClosed setting")
    void unavailableRedisTemplateRespectsFailClosed() {
        when(provider.getIfAvailable()).thenReturn(null);

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 10_000L))
                .expectNext(true)
                .verifyComplete();

        ReflectionTestUtils.setField(blacklistService, "failClosed", false);

        StepVerifier.create(blacklistService.isRevoked("jti-1", "user-1", 10_000L))
                .expectNext(false)
                .verifyComplete();
    }
}
