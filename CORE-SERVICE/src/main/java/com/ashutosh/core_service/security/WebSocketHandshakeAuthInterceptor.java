package com.ashutosh.core_service.security;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * HTTP-level guard for the WebSocket handshake.
 *
 * The API Gateway must inject the internal secret and verified user headers on the
 * UPGRADE request. We validate them here in constant time and store the trusted user
 * in the session attributes — never trusting user data supplied by the STOMP client.
 */
@Component
@Slf4j
public class WebSocketHandshakeAuthInterceptor implements HandshakeInterceptor {

    /** Key under which the trusted user is stored in the WebSocket session attributes. */
    public static final String WS_USER_ATTRIBUTE = "authenticatedUser";

    @Value("${gateway.internal-secret:}")
    private String expectedInternalSecret;

    @PostConstruct
    void validateConfiguration() {
        if (!StringUtils.hasText(expectedInternalSecret)) {
            throw new IllegalStateException("gateway.internal-secret must be configured and non-blank");
        }
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request,
                                   ServerHttpResponse response,
                                   WebSocketHandler wsHandler,
                                   Map<String, Object> attributes) {
        HttpHeaders headers = request.getHeaders();

        String receivedSecret = headers.getFirst(InternalGatewayFilter.HEADER_INTERNAL_SECRET);
        if (!constantTimeEquals(receivedSecret, expectedInternalSecret)) {
            log.warn("[CORE-SERVICE WS] Blocked handshake from {} - missing/invalid gateway secret",
                    request.getRemoteAddress());
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        String userId = headers.getFirst(InternalGatewayFilter.HEADER_USER_ID);
        String userEmail = headers.getFirst(InternalGatewayFilter.HEADER_USER_EMAIL);
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(userEmail)) {
            log.warn("[CORE-SERVICE WS] Blocked handshake - gateway did not forward required user headers ({}, {})",
                    InternalGatewayFilter.HEADER_USER_ID, InternalGatewayFilter.HEADER_USER_EMAIL);
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }

        String role = headers.getFirst(InternalGatewayFilter.HEADER_USER_ROLE);
        UserPrincipal principal = UserPrincipal.builder()
                .userId(userId.trim())
                .email(userEmail.trim())
                .role(StringUtils.hasText(role) ? role.trim() : "ROLE_USER")
                .build();

        attributes.put(WS_USER_ATTRIBUTE, principal);
        log.debug("[CORE-SERVICE WS] Handshake authenticated for user {} ({})",
                principal.getEmail(), principal.getUserId());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request,
                               ServerHttpResponse response,
                               WebSocketHandler wsHandler,
                               Exception exception) {
        // nothing to clean up
    }

    private boolean constantTimeEquals(String received, String expected) {
        if (received == null || expected == null) {
            return false;
        }
        return MessageDigest.isEqual(
                received.getBytes(StandardCharsets.UTF_8),
                expected.getBytes(StandardCharsets.UTF_8)
        );
    }
}
