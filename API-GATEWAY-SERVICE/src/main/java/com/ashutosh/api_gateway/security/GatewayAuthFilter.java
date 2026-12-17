package com.ashutosh.api_gateway.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.CollectionUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Reactive API Gateway authentication and security enforcement filter.
 * Enforces path-traversal rejection, spoofed header stripping, correlation ID propagation,
 * public allowlist vs fail-closed unknown-path rejection, JWT validation, and Redis token
 * revocation checking before injecting trusted internal headers for downstream services.
 */
@Slf4j
@Component
public class GatewayAuthFilter implements GlobalFilter, WebFilter, Ordered {

    public static final String HEADER_INTERNAL_SECRET = "X-Gateway-Internal-Secret";
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_EMAIL = "X-User-Email";
    public static final String HEADER_USER_ROLE = "X-User-Role";
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";
    public static final String HEADER_CF_CONNECTING_IP = "CF-Connecting-IP";
    public static final String HEADER_FORWARDED = "Forwarded";
    public static final String ACCESS_TOKEN_QUERY_PARAM = "access_token";

    private static final String PROCESSED_ATTR = GatewayAuthFilter.class.getName() + ".PROCESSED";

    private static final List<String> HEADERS_TO_STRIP = List.of(
            HEADER_INTERNAL_SECRET,
            HEADER_USER_ID,
            HEADER_USER_EMAIL,
            HEADER_USER_ROLE,
            HEADER_CF_CONNECTING_IP,
            HEADER_FORWARDED
    );

    private static final List<String> PUBLIC_PATH_PATTERNS = List.of(
            "/api/auth/**",
            "/api/gateway",
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/prometheus",
            "/actuator/info"
    );

    private static final List<String> PROTECTED_PATH_PATTERNS = List.of(
            "/api/core/**",
            "/api/notifications/**",
            "/api/users/**",
            "/ws-chat",
            "/ws-chat/**",
            "/ws-chat-sockjs",
            "/ws-chat-sockjs/**"
    );

    private static final List<String> WEBSOCKET_PATH_PATTERNS = List.of(
            "/ws-chat",
            "/ws-chat/**",
            "/ws-chat-sockjs",
            "/ws-chat-sockjs/**"
    );

    private final JwtValidator jwtValidator;
    private final TokenBlacklistService tokenBlacklistService;
    private final ObjectMapper objectMapper;
    private final Counter authSuccessCounter;
    private final Counter authRejectedCounter;
    private final Counter authBlacklistedCounter;
    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Value("${gateway.internal-secret}")
    private String gatewayInternalSecret;

    public GatewayAuthFilter(JwtValidator jwtValidator,
                             TokenBlacklistService tokenBlacklistService,
                             ObjectMapper objectMapper,
                             MeterRegistry meterRegistry) {
        this.jwtValidator = jwtValidator;
        this.tokenBlacklistService = tokenBlacklistService;
        this.objectMapper = objectMapper;
        this.authSuccessCounter = Counter.builder("gateway.auth.success")
                .description("Total requests successfully authenticated by the gateway")
                .register(meterRegistry);
        this.authRejectedCounter = Counter.builder("gateway.auth.rejected")
                .description("Total requests rejected due to missing, invalid, or expired tokens")
                .register(meterRegistry);
        this.authBlacklistedCounter = Counter.builder("gateway.auth.blacklisted")
                .description("Total requests rejected due to blacklisted or revoked tokens")
                .register(meterRegistry);
    }

    @PostConstruct
    public void init() {
        if (gatewayInternalSecret == null || gatewayInternalSecret.isBlank()) {
            throw new IllegalStateException("gateway.internal-secret must be configured and non-blank");
        }
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        return doFilter(exchange, chain::filter);
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (Boolean.TRUE.equals(exchange.getAttribute(PROCESSED_ATTR))) {
            return chain.filter(exchange);
        }
        return doFilter(exchange, chain::filter);
    }

    private Mono<Void> doFilter(ServerWebExchange exchange, Function<ServerWebExchange, Mono<Void>> next) {
        ServerHttpRequest request = exchange.getRequest();
        String correlationId = resolveCorrelationId(request);
        exchange.getResponse().getHeaders().set(HEADER_CORRELATION_ID, correlationId);

        String rawPath = request.getURI().getRawPath();
        if (hasSuspiciousRawPath(rawPath)) {
            log.warn("[API-GATEWAY] Rejected suspicious raw path: '{}' correlationId={}", rawPath, correlationId);
            return writeErrorResponse(
                    exchange,
                    HttpStatus.BAD_REQUEST,
                    "Malformed or unsafe request path",
                    correlationId
            );
        }

        // Always strip untrusted/spoofed headers and propagate correlation ID
        ServerHttpRequest sanitizedRequest = request.mutate()
                .headers(headers -> {
                    HEADERS_TO_STRIP.forEach(headers::remove);
                    headers.set(HEADER_CORRELATION_ID, correlationId);
                })
                .build();
        ServerWebExchange sanitizedExchange = markProcessed(exchange.mutate().request(sanitizedRequest).build());

        if (HttpMethod.OPTIONS.equals(request.getMethod())) {
            return next.apply(sanitizedExchange);
        }

        String path = request.getPath().pathWithinApplication().value();

        if (isPublicPath(path)) {
            log.debug("[API-GATEWAY] Allowing public path={} correlationId={}", path, correlationId);
            return next.apply(sanitizedExchange);
        }

        if (!isProtectedPath(path)) {
            log.warn("[API-GATEWAY] Fail-closed 404 for unknown path={} correlationId={}", path, correlationId);
            return writeErrorResponse(
                    sanitizedExchange,
                    HttpStatus.NOT_FOUND,
                    "Resource not found",
                    correlationId
            );
        }

        boolean wsPath = isWebSocketPath(path);
        String token = extractToken(request, wsPath);
        if (token == null || token.isBlank()) {
            authRejectedCounter.increment();
            log.warn("[API-GATEWAY] Rejected unauthenticated request to protected path={} correlationId={}",
                    path, correlationId);
            return writeErrorResponse(
                    sanitizedExchange,
                    HttpStatus.UNAUTHORIZED,
                    "Missing or invalid Bearer token",
                    correlationId
            );
        }

        JwtValidator.ValidationResult validationResult = jwtValidator.validate(token);
        if (!validationResult.isValid()) {
            authRejectedCounter.increment();
            log.warn("[API-GATEWAY] Rejected request to path={} due to {} token correlationId={}",
                    path, validationResult.status(), correlationId);
            return writeErrorResponse(
                    sanitizedExchange,
                    HttpStatus.UNAUTHORIZED,
                    "Authentication failed: " + validationResult.message(),
                    correlationId
            );
        }

        return tokenBlacklistService.isRevoked(
                        validationResult.getJti(),
                        validationResult.getUserId(),
                        validationResult.getIssuedAtMillis())
                .flatMap(revoked -> {
                    if (Boolean.TRUE.equals(revoked)) {
                        authBlacklistedCounter.increment();
                        log.warn("[API-GATEWAY] Rejected revoked token jti={} userId={} path={} correlationId={}",
                                validationResult.getJti(), validationResult.getUserId(), path, correlationId);
                        return writeErrorResponse(
                                sanitizedExchange,
                                HttpStatus.UNAUTHORIZED,
                                "Token has been revoked",
                                correlationId
                        );
                    }

                    ServerHttpRequest authenticatedRequest = buildAuthenticatedRequest(
                            sanitizedRequest,
                            validationResult,
                            correlationId,
                            wsPath
                    );
                    ServerWebExchange authenticatedExchange = markProcessed(
                            sanitizedExchange.mutate().request(authenticatedRequest).build()
                    );
                    authSuccessCounter.increment();
                    log.debug("[API-GATEWAY] Authenticated userId={} role={} path={} correlationId={}",
                            validationResult.getUserId(), validationResult.getRole(), path, correlationId);
                    return next.apply(authenticatedExchange);
                });
    }

    private ServerWebExchange markProcessed(ServerWebExchange exchange) {
        exchange.getAttributes().put(PROCESSED_ATTR, Boolean.TRUE);
        return exchange;
    }

    private ServerHttpRequest buildAuthenticatedRequest(ServerHttpRequest sanitizedRequest,
                                                        JwtValidator.ValidationResult result,
                                                        String correlationId,
                                                        boolean wsPath) {
        ServerHttpRequest.Builder builder = sanitizedRequest.mutate()
                .headers(headers -> {
                    HEADERS_TO_STRIP.forEach(headers::remove);
                    headers.set(HEADER_INTERNAL_SECRET, gatewayInternalSecret);
                    headers.set(HEADER_USER_ID, result.getUserId());
                    headers.set(HEADER_USER_EMAIL, result.getEmail());
                    headers.set(HEADER_USER_ROLE, result.getRole());
                    headers.set(HEADER_CORRELATION_ID, correlationId);
                });

        if (wsPath && sanitizedRequest.getQueryParams().containsKey(ACCESS_TOKEN_QUERY_PARAM)) {
            builder.uri(stripAccessTokenQueryParam(sanitizedRequest));
        }

        return builder.build();
    }

    private URI stripAccessTokenQueryParam(ServerHttpRequest request) {
        MultiValueMap<String, String> remainingParams = new LinkedMultiValueMap<>(request.getQueryParams());
        remainingParams.remove(ACCESS_TOKEN_QUERY_PARAM);
        MultiValueMap<String, String> encodedParams = ServerWebExchangeUtils.encodeQueryParams(remainingParams);
        return UriComponentsBuilder.fromUri(request.getURI())
                .replaceQueryParams(CollectionUtils.unmodifiableMultiValueMap(encodedParams))
                .build(true)
                .toUri();
    }

    private String extractToken(ServerHttpRequest request, boolean wsPath) {
        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String bearerToken = authHeader.substring(7).trim();
            if (!bearerToken.isEmpty()) {
                return bearerToken;
            }
        }
        if (wsPath) {
            String queryToken = request.getQueryParams().getFirst(ACCESS_TOKEN_QUERY_PARAM);
            if (queryToken != null && !queryToken.isBlank()) {
                return queryToken.trim();
            }
        }
        return null;
    }

    private String resolveCorrelationId(ServerHttpRequest request) {
        String incoming = request.getHeaders().getFirst(HEADER_CORRELATION_ID);
        if (incoming == null || incoming.isBlank() || incoming.length() > 128 || containsControlChars(incoming)) {
            return UUID.randomUUID().toString();
        }
        return incoming.trim();
    }

    private boolean hasSuspiciousRawPath(String rawPath) {
        if (rawPath == null || rawPath.isEmpty()) {
            return true;
        }
        String lower = rawPath.toLowerCase(Locale.ROOT);
        if (rawPath.contains("..")
                || rawPath.contains(";")
                || rawPath.contains("//")
                || rawPath.contains("\\")
                || lower.contains("%2e")
                || lower.contains("%2f")
                || lower.contains("%5c")
                || lower.contains("%00")) {
            return true;
        }
        return containsControlChars(rawPath);
    }

    private boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private boolean isPublicPath(String path) {
        return PUBLIC_PATH_PATTERNS.stream().anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private boolean isProtectedPath(String path) {
        return PROTECTED_PATH_PATTERNS.stream().anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private boolean isWebSocketPath(String path) {
        return WEBSOCKET_PATH_PATTERNS.stream().anyMatch(pattern -> pathMatcher.match(pattern, path));
    }

    private Mono<Void> writeErrorResponse(ServerWebExchange exchange,
                                          HttpStatus status,
                                          String message,
                                          String correlationId) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(HEADER_CORRELATION_ID, correlationId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status.value());
        body.put("error", status.getReasonPhrase());
        body.put("message", message);
        body.put("correlationId", correlationId);

        byte[] bytes;
        try {
            bytes = objectMapper.writeValueAsBytes(body);
        } catch (JacksonException ex) {
            log.error("[API-GATEWAY] Failed to serialize error response JSON: {}", ex.getMessage());
            bytes = ("{\"status\":" + status.value() + ",\"error\":\"" + status.getReasonPhrase() + "\"}")
                    .getBytes(StandardCharsets.UTF_8);
        }

        DataBuffer buffer = response.bufferFactory().wrap(bytes);
        return response.writeWith(Mono.just(buffer));
    }
}
