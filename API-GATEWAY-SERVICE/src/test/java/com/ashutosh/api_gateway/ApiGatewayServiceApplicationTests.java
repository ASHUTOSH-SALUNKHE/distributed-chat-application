package com.ashutosh.api_gateway;

import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.cloud.gateway.config.GatewayProperties;
import org.springframework.cloud.gateway.config.GlobalCorsProperties;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.cors.CorsConfiguration;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class ApiGatewayServiceApplicationTests {

    @LocalServerPort
    private int port;

    @Autowired
    private WebTestClient webTestClient;

    @Autowired
    private GatewayProperties gatewayProperties;

    @Autowired
    private GlobalCorsProperties globalCorsProperties;

    @Autowired
    private TimeLimiterRegistry timeLimiterRegistry;

    @Test
    @DisplayName("Gateway context loads with expected routes, CORS, trusted proxies, and Resilience4j timeouts")
    void contextAndGatewayConfigurationLoads() {
        List<RouteDefinition> routes = gatewayProperties.getRoutes();
        assertEquals(4, routes.size());
        assertEquals("CORE-SERVICE-WS", routes.get(0).getId());
        assertEquals("lb:ws://CORE-SERVICE", routes.get(0).getUri().toString());
        assertEquals("AUTH-SERVICE", routes.get(1).getId());
        assertEquals("CORE-SERVICE", routes.get(2).getId());
        assertEquals("NOTIFICATION-SERVICE", routes.get(3).getId());

        assertNotNull(gatewayProperties.getTrustedProxies());
        assertDoesNotThrow(() -> Pattern.compile(gatewayProperties.getTrustedProxies()));

        CorsConfiguration cors = globalCorsProperties.getCorsConfigurations().get("/**");
        assertNotNull(cors);
        assertTrue(cors.getAllowedOriginPatterns().contains("http://localhost:3000"));
        assertTrue(cors.getAllowedOriginPatterns().contains("http://localhost:5173"));

        assertEquals(Duration.ofSeconds(8),
                timeLimiterRegistry.timeLimiter("authCircuitBreaker").getTimeLimiterConfig().getTimeoutDuration());
        assertEquals(Duration.ofSeconds(5),
                timeLimiterRegistry.timeLimiter("coreCircuitBreaker").getTimeLimiterConfig().getTimeoutDuration());
        assertEquals(Duration.ofSeconds(5),
                timeLimiterRegistry.timeLimiter("notificationCircuitBreaker").getTimeLimiterConfig().getTimeoutDuration());
    }

    @Test
    @DisplayName("GET /api/gateway returns 200 JSON without port disclosure and includes X-Correlation-Id")
    void gatewayStatusEndpointReturnsCleanJson() {
        webTestClient.get().uri("/api/gateway")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectHeader().exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.service").isEqualTo("API-GATEWAY-SERVICE")
                .jsonPath("$.status").isEqualTo("UP")
                .jsonPath("$.timestamp").isNotEmpty()
                .jsonPath("$.port").doesNotExist();
    }

    @Test
    @DisplayName("Actuator health, info, and prometheus endpoints are publicly accessible")
    void actuatorEndpointsArePublic() {
        webTestClient.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk();

        webTestClient.get().uri("/actuator/info")
                .exchange()
                .expectStatus().isOk();

        webTestClient.get().uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    @DisplayName("Protected routes without Authorization return 401 Unauthorized JSON")
    void protectedRoutesWithoutAuthReturn401() {
        webTestClient.get().uri("/api/core/chats")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectHeader().exists("X-Correlation-Id")
                .expectBody()
                .jsonPath("$.status").isEqualTo(401);

        webTestClient.get().uri("/api/users/me")
                .exchange()
                .expectStatus().isUnauthorized();

        webTestClient.get().uri("/api/notifications/unread")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    @DisplayName("Direct external calls to /fallback/** and unknown paths fail closed with 404")
    void fallbackAndUnknownPathsReturn404() {
        webTestClient.get().uri("/fallback/core")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON);

        webTestClient.get().uri("/unknown/route")
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON);
    }

    @Test
    @DisplayName("Path traversal returns 400 Bad Request JSON")
    void pathTraversalReturns400() {
        webTestClient.get().uri(URI.create("http://localhost:" + port + "/api/core/%2e%2e/secret"))
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON);
    }

    @Test
    @DisplayName("CORS preflight OPTIONS request succeeds with CORS headers")
    void optionsPreflightReturnsCorsHeaders() {
        webTestClient.options().uri("/api/core/chats")
                .header("Origin", "http://localhost:3000")
                .header("Access-Control-Request-Method", "GET")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:3000")
                .expectHeader().exists("X-Correlation-Id");
    }
}
