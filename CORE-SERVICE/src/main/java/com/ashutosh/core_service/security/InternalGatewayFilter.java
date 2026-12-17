package com.ashutosh.core_service.security;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Filter that protects CORE-SERVICE from direct invocation by external clients.
 * Only requests carrying the verified internal secret injected by the API Gateway are permitted,
 * except for explicitly whitelisted public actuator endpoints.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InternalGatewayFilter extends OncePerRequestFilter {

    public static final String HEADER_INTERNAL_SECRET = "X-Gateway-Internal-Secret";
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_EMAIL = "X-User-Email";
    public static final String HEADER_USER_ROLE = "X-User-Role";

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final List<String> PERMITTED_ACTUATOR_PATTERNS = List.of(
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/prometheus",
            "/actuator/info"
    );

    private final ObjectMapper objectMapper;

    @Value("${gateway.internal-secret:}")
    private String expectedInternalSecret;

    public InternalGatewayFilter() {
        this.objectMapper = JsonMapper.builder().build();
    }

    @Autowired
    public InternalGatewayFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void validateConfiguration() {
        if (!StringUtils.hasText(expectedInternalSecret)) {
            throw new IllegalStateException("gateway.internal-secret must be configured and non-blank");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String path = extractPath(request);
        log.debug("[CORE-SERVICE] Incoming request path: {}, Method: {}", path, request.getMethod());

        if (isPermittedActuatorPath(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        // Validate internal secret header from API Gateway in constant time
        String receivedSecret = request.getHeader(HEADER_INTERNAL_SECRET);
        if (!constantTimeEquals(receivedSecret, expectedInternalSecret)) {
            log.warn("[CORE-SERVICE] Blocked direct access attempt to '{}' from IP: {}. Missing or invalid gateway secret.",
                    path, request.getRemoteAddr());
            writeErrorResponse(
                    response,
                    HttpServletResponse.SC_FORBIDDEN,
                    "Forbidden",
                    "Access Denied: Direct access to CORE-SERVICE is blocked. Requests must go through API Gateway."
            );
            return;
        }

        // Require non-blank X-User-Id and X-User-Email forwarded by API Gateway
        String userId = request.getHeader(HEADER_USER_ID);
        String userEmail = request.getHeader(HEADER_USER_EMAIL);
        if (!StringUtils.hasText(userId) || !StringUtils.hasText(userEmail)) {
            log.warn("[CORE-SERVICE] Blocked request to '{}' - missing required user identity headers", path);
            writeErrorResponse(
                    response,
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "Unauthorized",
                    "Missing required authenticated user headers (X-User-Id and X-User-Email)"
            );
            return;
        }

        String userRole = request.getHeader(HEADER_USER_ROLE);

        UserPrincipal principal = UserPrincipal.builder()
                .userId(userId.trim())
                .email(userEmail.trim())
                .role(StringUtils.hasText(userRole) ? userRole.trim() : "ROLE_USER")
                .build();

        UserContext.set(principal);
        log.debug("[CORE-SERVICE] Request authenticated via API Gateway for user: {} (ID: {})",
                principal.getEmail(), principal.getUserId());

        try {
            filterChain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }

    private String extractPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (StringUtils.hasText(contextPath) && uri != null && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private boolean isPermittedActuatorPath(String path) {
        if (path == null || path.contains("..") || path.contains(";")) {
            return false;
        }
        return PERMITTED_ACTUATOR_PATTERNS.stream()
                .anyMatch(pattern -> PATH_MATCHER.match(pattern, path));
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

    private void writeErrorResponse(HttpServletResponse response,
                                    int status,
                                    String error,
                                    String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status);
        body.put("error", error);
        body.put("message", message);

        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
