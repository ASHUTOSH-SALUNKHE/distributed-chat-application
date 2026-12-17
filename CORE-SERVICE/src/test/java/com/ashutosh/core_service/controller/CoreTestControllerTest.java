package com.ashutosh.core_service.controller;

import com.ashutosh.core_service.security.InternalGatewayFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CoreTestControllerTest {

    private MockMvc mockMvc;
    private static final String VALID_GATEWAY_SECRET = "dev-gateway-internal-secret-change-in-prod-2026";

    @BeforeEach
    void setUp() {
        CoreTestController controller = new CoreTestController();

        InternalGatewayFilter filter = new InternalGatewayFilter();
        ReflectionTestUtils.setField(filter, "expectedInternalSecret", VALID_GATEWAY_SECRET);

        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .addFilters(filter)
                .build();
    }

    @Test
    @DisplayName("Direct access to CORE-SERVICE without gateway secret header must be blocked with 403 Forbidden")
    void directAccessWithoutGatewaySecretShouldBeBlocked() throws Exception {
        mockMvc.perform(get("/api/core/test"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access Denied: Direct access to CORE-SERVICE is blocked. Requests must go through API Gateway."));
    }

    @Test
    @DisplayName("Direct access with invalid gateway secret header must be blocked with 403 Forbidden")
    void directAccessWithInvalidGatewaySecretShouldBeBlocked() throws Exception {
        mockMvc.perform(get("/api/core/test")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, "wrong-secret-token"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    @DisplayName("Valid secret with missing user ID or email returns 401 Unauthorized")
    void validSecretWithoutUserHeadersReturns401() throws Exception {
        mockMvc.perform(get("/api/core/test")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "11111111-2222-3333-4444-555555555555"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"));
    }

    @Test
    @DisplayName("Access with valid gateway secret and user headers succeeds without exposing internal port or principal name")
    void accessThroughGatewayShouldSucceed() throws Exception {
        mockMvc.perform(get("/api/core/test")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "11111111-2222-3333-4444-555555555555")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.service").value("CORE-SERVICE"))
                .andExpect(jsonPath("$.data.port").doesNotExist())
                .andExpect(jsonPath("$.data.authenticatedUser.email").value("alice@chat.com"))
                .andExpect(jsonPath("$.data.authenticatedUser.userId").value("11111111-2222-3333-4444-555555555555"))
                .andExpect(jsonPath("$.data.authenticatedUser.role").value("ROLE_USER"))
                .andExpect(jsonPath("$.data.authenticatedUser.name").doesNotExist());
    }

    @Test
    @DisplayName("Current user endpoint (/api/core/me) should return the authenticated user")
    void currentUserEndpointShouldReturnUser() throws Exception {
        mockMvc.perform(get("/api/core/me")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "22222222-3333-4444-5555-666666666666")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "bob@chat.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value("bob@chat.com"))
                .andExpect(jsonPath("$.data.userId").value("22222222-3333-4444-5555-666666666666"))
                .andExpect(jsonPath("$.data.name").doesNotExist());
    }

    @Test
    @DisplayName("InternalGatewayFilter rejects blank gateway secret on startup validation")
    void blankGatewaySecretRejectedAtStartup() {
        InternalGatewayFilter filter = new InternalGatewayFilter();
        ReflectionTestUtils.setField(filter, "expectedInternalSecret", "   ");
        assertThrows(IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(filter, "validateConfiguration"));
    }
}
