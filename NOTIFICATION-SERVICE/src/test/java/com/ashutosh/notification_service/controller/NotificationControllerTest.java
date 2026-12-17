package com.ashutosh.notification_service.controller;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.dto.NotificationLog;
import com.ashutosh.notification_service.entity.NotificationStatus;
import com.ashutosh.notification_service.security.InternalGatewayFilter;
import com.ashutosh.notification_service.security.UserContext;
import com.ashutosh.notification_service.security.UserPrincipal;
import com.ashutosh.notification_service.service.EmailNotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    private MockMvc mockMvc;
    private static final String VALID_GATEWAY_SECRET = "dev-gateway-internal-secret-change-in-prod-2026";

    @Mock
    private EmailNotificationService emailNotificationService;

    @InjectMocks
    private NotificationController notificationController;

    @BeforeEach
    void setUp() {
        InternalGatewayFilter filter = new InternalGatewayFilter();
        ReflectionTestUtils.setField(filter, "expectedInternalSecret", VALID_GATEWAY_SECRET);

        mockMvc = MockMvcBuilders.standaloneSetup(notificationController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(filter)
                .build();
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    @DisplayName("Direct access without gateway secret is blocked with 403 Forbidden")
    void directAccessShouldBeBlocked() throws Exception {
        mockMvc.perform(get("/api/notifications/health"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    @DisplayName("Wrong gateway secret is blocked with 403 Forbidden")
    void wrongGatewaySecretShouldBeBlocked() throws Exception {
        mockMvc.perform(get("/api/notifications/health")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, "wrong-secret"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("Access to health with valid gateway secret returns 200 OK")
    void accessThroughGatewayShouldReturnOk() throws Exception {
        mockMvc.perform(get("/api/notifications/health")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("NOTIFICATION-SERVICE"))
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("Sensitive actuator endpoints like /actuator/env are blocked without gateway secret")
    void nonPermittedActuatorEndpointShouldBeBlocked() throws Exception {
        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("GET /history without user context headers returns 403 Forbidden")
    void historyWithoutUserContextShouldReturnForbidden() throws Exception {
        mockMvc.perform(get("/api/notifications/history")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(emailNotificationService);
    }

    @Test
    @DisplayName("GET /history returns paginated user-scoped logs and clears UserContext")
    void historyWithUserContextReturnsPagedLogs() throws Exception {
        NotificationLog entry = NotificationLog.builder()
                .id(UUID.randomUUID())
                .messageId(UUID.randomUUID())
                .senderEmail("alice@example.com")
                .recipientId("user-2")
                .recipientEmail("bob@example.com")
                .subject("New message from alice@example.com on ChatApp")
                .status(NotificationStatus.SENT)
                .details("Delivered via SMTP")
                .timestamp(Instant.now())
                .build();

        when(emailNotificationService.getLogsForUser(any(UserPrincipal.class), eq(0), eq(20)))
                .thenReturn(new PageImpl<>(List.of(entry), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/notifications/history")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "user-2")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "bob@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].recipientEmail").value("bob@example.com"))
                .andExpect(jsonPath("$.content[0].status").value("SENT"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20));

        ArgumentCaptor<UserPrincipal> principalCaptor = ArgumentCaptor.forClass(UserPrincipal.class);
        verify(emailNotificationService).getLogsForUser(principalCaptor.capture(), eq(0), eq(20));
        assertEquals("user-2", principalCaptor.getValue().getUserId());
        assertEquals("bob@example.com", principalCaptor.getValue().getEmail());
        assertEquals("ROLE_USER", principalCaptor.getValue().getRole());
        assertNull(UserContext.get(), "UserContext ThreadLocal must be cleared after request");
    }

    @Test
    @DisplayName("POST /test-mail forbids non-admin users from targeting another user's email")
    void testMailShouldForbidTargetingOtherUserForNonAdmin() throws Exception {
        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "user-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientEmail": "bob@example.com",
                                  "content": "Unauthorized target test"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verifyNoInteractions(emailNotificationService);
    }

    @Test
    @DisplayName("POST /test-mail allows user to target own email and forces sender to currentUser email")
    void testMailShouldAllowSelfTargetingAndForceSender() throws Exception {
        when(emailNotificationService.sendTestNotification(any(ChatMessageEvent.class))).thenReturn(true);

        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "user-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientEmail": "ALICE@example.com",
                                  "content": "Self test notification"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.senderEmail").value("alice@example.com"))
                .andExpect(jsonPath("$.recipientEmail").value("ALICE@example.com"));

        ArgumentCaptor<ChatMessageEvent> eventCaptor = ArgumentCaptor.forClass(ChatMessageEvent.class);
        verify(emailNotificationService).sendTestNotification(eventCaptor.capture());
        assertEquals("alice@example.com", eventCaptor.getValue().getSenderEmail());
        assertEquals("user-1", eventCaptor.getValue().getSenderId());
    }

    @Test
    @DisplayName("POST /test-mail allows ROLE_ADMIN to target another user while forcing sender to admin email")
    void testMailShouldAllowAdminToTargetOtherUser() throws Exception {
        when(emailNotificationService.sendTestNotification(any(ChatMessageEvent.class))).thenReturn(true);

        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "admin-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "admin@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientEmail": "bob@example.com",
                                  "content": "Admin diagnostic test"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.senderEmail").value("admin@example.com"))
                .andExpect(jsonPath("$.recipientEmail").value("bob@example.com"));

        ArgumentCaptor<ChatMessageEvent> eventCaptor = ArgumentCaptor.forClass(ChatMessageEvent.class);
        verify(emailNotificationService).sendTestNotification(eventCaptor.capture());
        assertEquals("admin@example.com", eventCaptor.getValue().getSenderEmail());
        assertNull(eventCaptor.getValue().getRecipientId());
    }

    @Test
    @DisplayName("POST /test-mail returns 502 Bad Gateway when SMTP dispatch fails")
    void testMailShouldReturn502WhenSmtpFails() throws Exception {
        when(emailNotificationService.sendTestNotification(any(ChatMessageEvent.class))).thenReturn(false);

        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "user-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientEmail": "alice@example.com",
                                  "content": "Testing SMTP failure"
                                }
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.status").value(502));
    }

    @Test
    @DisplayName("POST /test-mail returns 400 Bad Request on invalid payload or malformed JSON")
    void testMailShouldReturn400OnValidationOrJsonErrors() throws Exception {
        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "user-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientEmail": "not-an-email",
                                  "content": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "user-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@example.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }
}
