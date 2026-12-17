package com.ashutosh.notification_service.security;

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
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Servlet filter enforcing internal API Gateway authentication on NOTIFICATION-SERVICE
 * and populating {@link UserContext} from trusted gateway headers.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class InternalGatewayFilter extends OncePerRequestFilter {

    public static final String HEADER_INTERNAL_SECRET = "X-Gateway-Internal-Secret";
    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_USER_EMAIL = "X-User-Email";
    public static final String HEADER_USER_ROLE = "X-User-Role";

    private final ObjectMapper objectMapper;

    @Value("${gateway.internal-secret:dev-gateway-internal-secret-change-in-prod-2026}")
    private String expectedInternalSecret;

    public InternalGatewayFilter() {
        this(JsonMapper.builder().build());
    }

    @Autowired
    public InternalGatewayFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    void validateSecretConfiguration() {
        if (expectedInternalSecret == null || expectedInternalSecret.isBlank()) {
            throw new IllegalStateException("gateway.internal-secret must be configured and non-blank");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = resolvePath(request);

        if (isPermittedActuatorPath(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String receivedSecret = request.getHeader(HEADER_INTERNAL_SECRET);
        if (!isValidSecret(receivedSecret)) {
            log.warn("[NOTIFICATION-SERVICE] Blocked direct access attempt to '{}' from IP: {}. Missing/invalid gateway secret.",
                    path, request.getRemoteAddr());
            writeForbiddenResponse(response);
            return;
        }

        UserContext.clear();
        String userId = trimToNull(request.getHeader(HEADER_USER_ID));
        String userEmail = trimToNull(request.getHeader(HEADER_USER_EMAIL));
        String userRole = trimToNull(request.getHeader(HEADER_USER_ROLE));

        if (userId != null || userEmail != null) {
            UserPrincipal principal = UserPrincipal.builder()
                    .userId(userId)
                    .email(userEmail)
                    .role(userRole != null ? userRole : "ROLE_USER")
                    .build();
            UserContext.set(principal);
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }

    private String resolvePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    private boolean isPermittedActuatorPath(String path) {
        if (path == null || path.contains("..") || path.contains(";")) {
            return false;
        }
        return "/actuator/health".equals(path)
                || path.startsWith("/actuator/health/")
                || "/actuator/prometheus".equals(path)
                || "/actuator/info".equals(path);
    }

    private boolean isValidSecret(String receivedSecret) {
        if (receivedSecret == null || expectedInternalSecret == null || expectedInternalSecret.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                receivedSecret.getBytes(StandardCharsets.UTF_8),
                expectedInternalSecret.getBytes(StandardCharsets.UTF_8)
        );
    }

    private void writeForbiddenResponse(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);

        Map<String, Object> errorBody = new LinkedHashMap<>();
        errorBody.put("timestamp", Instant.now().toString());
        errorBody.put("status", HttpServletResponse.SC_FORBIDDEN);
        errorBody.put("error", "Forbidden");
        errorBody.put("message", "Access Denied: Direct access to NOTIFICATION-SERVICE is blocked. Requests must go through API Gateway.");

        response.getWriter().write(objectMapper.writeValueAsString(errorBody));
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
