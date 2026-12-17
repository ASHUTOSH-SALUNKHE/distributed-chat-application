package com.ashutosh.notification_service;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.entity.NotificationLogEntity;
import com.ashutosh.notification_service.entity.NotificationStatus;
import com.ashutosh.notification_service.repository.NotificationLogRepository;
import com.ashutosh.notification_service.security.InternalGatewayFilter;
import com.ashutosh.notification_service.service.EmailNotificationService;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NotificationServiceApplicationTests {

    private static final String GATEWAY_SECRET = "dev-gateway-internal-secret-change-in-prod-2026";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private InternalGatewayFilter internalGatewayFilter;

    @Autowired
    private NotificationLogRepository notificationLogRepository;

    @Autowired
    private EmailNotificationService emailNotificationService;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        notificationLogRepository.deleteAll();
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(internalGatewayFilter)
                .build();

        when(javaMailSender.createMimeMessage())
                .thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
        doNothing().when(javaMailSender).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("Spring context boots with H2 PostgreSQL mode + Flyway + ddl-auto=validate")
    void contextLoadsAndActuatorProbesArePermitted() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("End-to-end DB idempotency and user-scoped history retrieval via Flyway-migrated H2")
    void endToEndPersistenceIdempotencyAndHistoryScoping() throws Exception {
        UUID msgId1 = UUID.randomUUID();
        ChatMessageEvent event1 = ChatMessageEvent.builder()
                .messageId(msgId1)
                .conversationId(UUID.randomUUID())
                .senderId("alice-id")
                .senderEmail("alice@example.com")
                .recipientId("bob-id")
                .recipientEmail("bob@example.com")
                .content("Hello Bob from Flyway test")
                .sentAt(Instant.now())
                .build();

        emailNotificationService.processKafkaNotification(event1);
        emailNotificationService.processKafkaNotification(event1);

        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
        NotificationLogEntity saved = notificationLogRepository.findByMessageId(msgId1).orElseThrow();
        assertEquals(NotificationStatus.SENT, saved.getStatus());

        mockMvc.perform(post("/api/notifications/test-mail")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "alice-id")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recipientEmail": "alice@example.com",
                                  "content": "Alice self-test email"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Bob sees only Bob's notification
        mockMvc.perform(get("/api/notifications/history?page=0&size=20")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "bob-id")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "bob@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].recipientEmail").value("bob@example.com"));

        // Admin sees both Alice's and Bob's notifications
        mockMvc.perform(get("/api/notifications/history?page=0&size=20")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, "admin-id")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "admin@example.com")
                        .header(InternalGatewayFilter.HEADER_USER_ROLE, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }
}
