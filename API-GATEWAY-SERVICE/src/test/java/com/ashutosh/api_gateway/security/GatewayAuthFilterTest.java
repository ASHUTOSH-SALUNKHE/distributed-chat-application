package com.ashutosh.api_gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.SecretKey;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GatewayAuthFilterTest {

    private static final String TEST_SECRET = "7f4e9b2c8d1a6f3e5b0c9d8a7e6f5c4b3a2d1e0f9a8b7c6d5e4f3a2b1c0d9e8f";
    private static final String GATEWAY_SECRET = "dev-gateway-internal-secret-change-in-prod-2026";

    private JwtValidator jwtValidator;
    private TokenBlacklistService tokenBlacklistService;
    private SimpleMeterRegistry meterRegistry;
    private GatewayAuthFilter gatewayAuthFilter;
    private SecretKey secretKey;

    @BeforeEach
    void setUp() {
        jwtValidator = new JwtValidator();
        ReflectionTestUtils.setField(jwtValidator, "secret", TEST_SECRET);
        jwtValidator.init();

        tokenBlacklistService = mock(TokenBlacklistService.class);
        when(tokenBlacklistService.isRevoked(anyString(), anyString(), any())).thenReturn(Mono.just(false));

        meterRegistry = new SimpleMeterRegistry();
        gatewayAuthFilter = new GatewayAuthFilter(jwtValidator, tokenBlacklistService, new ObjectMapper(), meterRegistry);
        ReflectionTestUtils.setField(gatewayAuthFilter, "gatewayInternalSecret", GATEWAY_SECRET);
        gatewayAuthFilter.init();

        secretKey = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
    }

    private String generateToken(String email, UUID userId, String role) {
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
    @DisplayName("@PostConstruct rejects blank gateway internal secret")
    void initRejectsBlankInternalSecret() {
        GatewayAuthFilter filter = new GatewayAuthFilter(jwtValidator, tokenBlacklistService, new ObjectMapper(), meterRegistry);
        ReflectionTestUtils.setField(filter, "gatewayInternalSecret", " ");
        assertThrows(IllegalStateException.class, filter::init);
    }

    @Test
    @DisplayName("Filter order is Ordered.HIGHEST_PRECEDENCE + 10")
    void orderIsHighestPrecedencePlusTen() {
        assertEquals(Ordered.HIGHEST_PRECEDENCE + 10, gatewayAuthFilter.getOrder());
    }

    @Test
    @DisplayName("Suspicious raw paths (.., ;, %2e, %2f, %5c, //, control chars) return 400 Bad Request JSON")
    void suspiciousRawPathsReturn400() {
        String[] badPaths = {
                "/api/core/../secret",
                "/api/auth/login;jsessionid=123",
                "/api/core/%2e%2e/secret",
                "/api/core/a%2fb",
                "/api/core/a%5cb",
                "/api/core//test",
                "/api/core/test%00"
        };

        for (String badPath : badPaths) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.method(HttpMethod.GET, URI.create("http://localhost:7070" + badPath))
            );
            AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
            GatewayFilterChain chain = ex -> {
                forwarded.set(ex);
                return Mono.empty();
            };

            StepVerifier.create(gatewayAuthFilter.filter(exchange, chain)).verifyComplete();

            assertEquals(HttpStatus.BAD_REQUEST, exchange.getResponse().getStatusCode(), "Path: " + badPath);
            assertNotNull(exchange.getResponse().getHeaders().getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID));
            assertNull(forwarded.get(), "Downstream chain must not be called for path: " + badPath);
        }
    }

    @Test
    @DisplayName("Public allowlist passes through without token and strips spoofed headers")
    void publicPathsPassAndStripSpoofedHeaders() {
        String[] publicPaths = {
                "/api/auth/login",
                "/api/gateway",
                "/actuator/health",
                "/actuator/health/liveness",
                "/actuator/prometheus",
                "/actuator/info"
        };

        for (String path : publicPaths) {
            MockServerWebExchange exchange = MockServerWebExchange.from(
                    MockServerHttpRequest.get(path)
                            .header(GatewayAuthFilter.HEADER_INTERNAL_SECRET, "spoofed-secret")
                            .header(GatewayAuthFilter.HEADER_USER_ID, "spoofed-id")
                            .header(GatewayAuthFilter.HEADER_USER_EMAIL, "spoofed@evil.com")
                            .header(GatewayAuthFilter.HEADER_USER_ROLE, "ROLE_ADMIN")
                            .header(GatewayAuthFilter.HEADER_CF_CONNECTING_IP, "1.2.3.4")
                            .header(GatewayAuthFilter.HEADER_FORWARDED, "for=1.2.3.4")
            );
            AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
            GatewayFilterChain chain = ex -> {
                forwarded.set(ex);
                return Mono.empty();
            };

            StepVerifier.create(gatewayAuthFilter.filter(exchange, chain)).verifyComplete();

            assertNotNull(forwarded.get(), "Public path should pass: " + path);
            HttpHeaders headers = forwarded.get().getRequest().getHeaders();
            assertNull(headers.getFirst(GatewayAuthFilter.HEADER_INTERNAL_SECRET));
            assertNull(headers.getFirst(GatewayAuthFilter.HEADER_USER_ID));
            assertNull(headers.getFirst(GatewayAuthFilter.HEADER_USER_EMAIL));
            assertNull(headers.getFirst(GatewayAuthFilter.HEADER_USER_ROLE));
            assertNull(headers.getFirst(GatewayAuthFilter.HEADER_CF_CONNECTING_IP));
            assertNull(headers.getFirst(GatewayAuthFilter.HEADER_FORWARDED));
            assertNotNull(headers.getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID));
            assertEquals(
                    headers.getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID),
                    exchange.getResponse().getHeaders().getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID)
            );
        }
    }

    @Test
    @DisplayName("Direct request to /fallback/** or unknown path fails closed with 404 Not Found")
    void unknownAndFallbackPathsReturn404() {
        String[] rejectedPaths = {"/fallback/core", "/fallback/auth", "/unknown/endpoint", "/api/gateway/extra"};

        for (String path : rejectedPaths) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
            AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
            GatewayFilterChain chain = ex -> {
                forwarded.set(ex);
                return Mono.empty();
            };

            StepVerifier.create(gatewayAuthFilter.filter(exchange, chain)).verifyComplete();

            assertEquals(HttpStatus.NOT_FOUND, exchange.getResponse().getStatusCode(), "Path: " + path);
            assertNull(forwarded.get());
        }
    }

    @Test
    @DisplayName("OPTIONS preflight passes cleanly without token")
    void optionsPreflightPasses() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.options("/api/core/messages")
                        .header(GatewayAuthFilter.HEADER_CORRELATION_ID, "corr-opt-1")
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        StepVerifier.create(gatewayAuthFilter.filter(exchange, chain)).verifyComplete();

        assertNotNull(forwarded.get());
        assertEquals("corr-opt-1", forwarded.get().getRequest().getHeaders().getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID));
        assertEquals("corr-opt-1", exchange.getResponse().getHeaders().getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID));
    }

    @Test
    @DisplayName("Protected path without token returns 401 and increments gateway.auth.rejected")
    void protectedPathWithoutTokenReturns401() {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/core/chats"));
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        StepVerifier.create(gatewayAuthFilter.filter(exchange, (GatewayFilterChain) ex -> {
            forwarded.set(ex);
            return Mono.empty();
        })).verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertNull(forwarded.get());
        assertEquals(1.0, meterRegistry.counter("gateway.auth.rejected").count());
    }

    @Test
    @DisplayName("Protected REST path rejects access_token query param when Authorization header is absent")
    void protectedRestPathRejectsQueryParamToken() {
        UUID userId = UUID.randomUUID();
        String token = generateToken("user@chat.com", userId, "ROLE_USER");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/core/chats?access_token=" + token)
        );

        StepVerifier.create(gatewayAuthFilter.filter(exchange, (GatewayFilterChain) ex -> Mono.empty()))
                .verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertEquals(1.0, meterRegistry.counter("gateway.auth.rejected").count());
    }

    @Test
    @DisplayName("Blacklisted/revoked token returns 401 and increments gateway.auth.blacklisted")
    void blacklistedTokenReturns401() {
        UUID userId = UUID.randomUUID();
        String token = generateToken("revoked@chat.com", userId, "ROLE_USER");
        when(tokenBlacklistService.isRevoked(anyString(), anyString(), any())).thenReturn(Mono.just(true));

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        StepVerifier.create(gatewayAuthFilter.filter(exchange, (GatewayFilterChain) ex -> {
            forwarded.set(ex);
            return Mono.empty();
        })).verifyComplete();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertNull(forwarded.get());
        assertEquals(1.0, meterRegistry.counter("gateway.auth.blacklisted").count());
        assertEquals(0.0, meterRegistry.counter("gateway.auth.success").count());
    }

    @Test
    @DisplayName("Valid JWT on protected paths strips spoofed headers, injects trusted headers, and increments gateway.auth.success")
    void validTokenInjectsTrustedHeaders() {
        UUID realUserId = UUID.randomUUID();
        String token = generateToken("legit@chat.com", realUserId, "ROLE_USER");

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/notifications/unread")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(GatewayAuthFilter.HEADER_INTERNAL_SECRET, "fake-secret")
                        .header(GatewayAuthFilter.HEADER_USER_ID, "fake-user")
                        .header(GatewayAuthFilter.HEADER_CF_CONNECTING_IP, "9.9.9.9")
                        .header(GatewayAuthFilter.HEADER_FORWARDED, "for=9.9.9.9")
                        .header(GatewayAuthFilter.HEADER_CORRELATION_ID, "trace-corr-123")
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        StepVerifier.create(gatewayAuthFilter.filter(exchange, (GatewayFilterChain) ex -> {
            forwarded.set(ex);
            return Mono.empty();
        })).verifyComplete();

        assertNotNull(forwarded.get());
        HttpHeaders forwardedHeaders = forwarded.get().getRequest().getHeaders();
        assertEquals(GATEWAY_SECRET, forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_INTERNAL_SECRET));
        assertEquals(realUserId.toString(), forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_USER_ID));
        assertEquals("legit@chat.com", forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_USER_EMAIL));
        assertEquals("ROLE_USER", forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_USER_ROLE));
        assertEquals("trace-corr-123", forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID));
        assertNull(forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_CF_CONNECTING_IP));
        assertNull(forwardedHeaders.getFirst(GatewayAuthFilter.HEADER_FORWARDED));
        assertEquals("trace-corr-123", exchange.getResponse().getHeaders().getFirst(GatewayAuthFilter.HEADER_CORRELATION_ID));
        assertEquals(1.0, meterRegistry.counter("gateway.auth.success").count());
    }

    @Test
    @DisplayName("WebSocket paths accept access_token query param, strip access_token from forwarded URI, and preserve other params")
    void webSocketQueryParamAuthStripsAccessToken() {
        UUID userId = UUID.randomUUID();
        String token = generateToken("ws@chat.com", userId, "ROLE_USER");

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/ws-chat?room=general&access_token=" + token + "&v=1")
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();

        StepVerifier.create(gatewayAuthFilter.filter(exchange, (GatewayFilterChain) ex -> {
            forwarded.set(ex);
            return Mono.empty();
        })).verifyComplete();

        assertNotNull(forwarded.get());
        URI forwardedUri = forwarded.get().getRequest().getURI();
        assertFalse(forwarded.get().getRequest().getQueryParams().containsKey(GatewayAuthFilter.ACCESS_TOKEN_QUERY_PARAM));
        assertEquals("general", forwarded.get().getRequest().getQueryParams().getFirst("room"));
        assertEquals("1", forwarded.get().getRequest().getQueryParams().getFirst("v"));
        assertFalse(forwardedUri.toString().contains("access_token"));
        assertEquals(userId.toString(), forwarded.get().getRequest().getHeaders().getFirst(GatewayAuthFilter.HEADER_USER_ID));
        assertEquals(1.0, meterRegistry.counter("gateway.auth.success").count());
    }

    @Test
    @DisplayName("WebFilter followed by GlobalFilter on same exchange runs authentication logic only once")
    void webFilterAndGlobalFilterIdempotency() {
        UUID userId = UUID.randomUUID();
        String token = generateToken("once@chat.com", userId, "ROLE_USER");
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/core/rooms")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        );

        AtomicReference<ServerWebExchange> afterWebFilter = new AtomicReference<>();
        WebFilterChain webFilterChain = ex -> {
            afterWebFilter.set(ex);
            return gatewayAuthFilter.filter(ex, (GatewayFilterChain) innerEx -> Mono.empty());
        };

        StepVerifier.create(gatewayAuthFilter.filter(exchange, webFilterChain)).verifyComplete();

        assertNotNull(afterWebFilter.get());
        assertEquals(1.0, meterRegistry.counter("gateway.auth.success").count());
    }
}
