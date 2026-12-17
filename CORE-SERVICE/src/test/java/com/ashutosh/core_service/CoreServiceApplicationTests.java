package com.ashutosh.core_service;

import com.ashutosh.core_service.dto.SendMessageRequest;
import com.ashutosh.core_service.entity.Conversation;
import com.ashutosh.core_service.entity.MessageStatus;
import com.ashutosh.core_service.entity.ProcessedMessage;
import com.ashutosh.core_service.entity.cassandra.ChatMessageCassandra;
import com.ashutosh.core_service.repository.cassandra.ChatMessageCassandraRepository;
import com.ashutosh.core_service.repository.jpa.ConversationRepository;
import com.ashutosh.core_service.repository.jpa.ProcessedMessageRepository;
import com.ashutosh.core_service.security.InternalGatewayFilter;
import com.ashutosh.core_service.security.UserPrincipal;
import com.ashutosh.core_service.service.ChatService;
import com.ashutosh.core_service.service.ProcessedMessageCleanupTask;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CoreServiceApplicationTests {

    @MockitoBean
    private ChatMessageCassandraRepository cassandraMessageRepository;

    @Autowired
    private ConversationRepository conversationRepository;

    @Autowired
    private ProcessedMessageRepository processedMessageRepository;

    @Autowired
    private ProcessedMessageCleanupTask processedMessageCleanupTask;

    @Autowired
    private ChatService chatService;

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Context loads with Flyway + Hibernate ddl-auto validate and permits public actuator endpoints only")
    void contextLoadsAndActuatorSecurityEnforced() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isOk());

        // Non-public actuator endpoints must require gateway secret
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, "dev-gateway-internal-secret-change-in-prod-2026")
                        .header(InternalGatewayFilter.HEADER_USER_ID, "admin-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "admin@chat.com"))
                .andExpect(status().isOk());
    }

    @Test
    @Transactional
    @DisplayName("ProcessedMessageRepository.insertIfAbsent scopes uniqueness by (senderId, idempotencyKey)")
    void processedMessageInsertIfAbsentScopedBySender() {
        String sharedKey = "retry-key-" + UUID.randomUUID();
        UUID convId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        ProcessedMessage aliceMsg = ProcessedMessage.builder()
                .id(UUID.randomUUID())
                .idempotencyKey(sharedKey)
                .messageId(UUID.randomUUID())
                .conversationId(convId)
                .senderId("alice-1")
                .senderEmail("alice@chat.com")
                .recipientId("bob-1")
                .recipientEmail("bob@chat.com")
                .content("Hello from Alice")
                .status(MessageStatus.SENT.name())
                .sentAt(now)
                .createdAt(now)
                .build();

        assertEquals(1, processedMessageRepository.insertIfAbsent(aliceMsg));

        // Duplicate (same sender + same key) returns 0 without throwing
        ProcessedMessage aliceRetry = ProcessedMessage.builder()
                .id(UUID.randomUUID())
                .idempotencyKey(sharedKey)
                .messageId(UUID.randomUUID())
                .conversationId(convId)
                .senderId("alice-1")
                .senderEmail("alice@chat.com")
                .recipientId("bob-1")
                .recipientEmail("bob@chat.com")
                .content("Duplicate")
                .status(MessageStatus.SENT.name())
                .sentAt(now)
                .createdAt(now)
                .build();

        assertEquals(0, processedMessageRepository.insertIfAbsent(aliceRetry));

        // Different sender with the SAME key succeeds (returns 1)
        ProcessedMessage bobMsg = ProcessedMessage.builder()
                .id(UUID.randomUUID())
                .idempotencyKey(sharedKey)
                .messageId(UUID.randomUUID())
                .conversationId(convId)
                .senderId("bob-1")
                .senderEmail("bob@chat.com")
                .recipientId("alice-1")
                .recipientEmail("alice@chat.com")
                .content("Hello from Bob")
                .status(MessageStatus.SENT.name())
                .sentAt(now)
                .createdAt(now)
                .build();

        assertEquals(1, processedMessageRepository.insertIfAbsent(bobMsg));
        assertTrue(processedMessageRepository.findBySenderIdAndIdempotencyKey("alice-1", sharedKey).isPresent());
        assertTrue(processedMessageRepository.findBySenderIdAndIdempotencyKey("bob-1", sharedKey).isPresent());
    }

    @Test
    @Transactional
    @DisplayName("Conversation JPA entity persists with optimistic locking version and unread counts")
    void conversationJpaPersistenceAndVersionCheck() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Conversation conv = Conversation.builder()
                .participant1Id("u-1-" + UUID.randomUUID())
                .participant1Email("u1@chat.com")
                .participant2Id("u-2-" + UUID.randomUUID())
                .participant2Email("u2@chat.com")
                .createdAt(now)
                .updatedAt(now)
                .build();

        conv.incrementUnreadFor(conv.getParticipant2Id());
        Conversation saved = conversationRepository.saveAndFlush(conv);

        assertNotNull(saved.getId());
        assertEquals(0L, saved.getVersion());
        assertEquals(1L, saved.getUnreadCountFor(conv.getParticipant2Id()));
    }

    @Test
    @DisplayName("ProcessedMessageCleanupTask purges rows older than 7 days")
    void cleanupTaskPurgesOldRows() {
        UUID oldId = UUID.randomUUID();
        UUID recentId = UUID.randomUUID();
        UUID convId = UUID.randomUUID();
        Instant eightDaysAgo = Instant.now().minus(8, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        processedMessageRepository.saveAndFlush(ProcessedMessage.builder()
                .idempotencyKey("old-" + oldId)
                .messageId(oldId)
                .conversationId(convId)
                .senderId("sender-cleanup")
                .createdAt(eightDaysAgo)
                .build());

        processedMessageRepository.saveAndFlush(ProcessedMessage.builder()
                .idempotencyKey("recent-" + recentId)
                .messageId(recentId)
                .conversationId(convId)
                .senderId("sender-cleanup")
                .createdAt(now)
                .build());

        processedMessageCleanupTask.purgeExpiredIdempotencyRecords();

        assertTrue(processedMessageRepository.findBySenderIdAndIdempotencyKey("sender-cleanup", "old-" + oldId).isEmpty());
        assertTrue(processedMessageRepository.findBySenderIdAndIdempotencyKey("sender-cleanup", "recent-" + recentId).isPresent());

        processedMessageRepository.deleteByCreatedAtBefore(Instant.now().plus(1, ChronoUnit.MINUTES));
    }

    @Test
    @DisplayName("Pagination limit validation rejects out-of-range limits with 400 Bad Request")
    void paginationLimitValidationRejectsInvalidLimits() throws Exception {
        UUID convId = UUID.randomUUID();

        mockMvc.perform(get("/api/core/chat/conversations/" + convId + "/messages")
                        .param("limit", "0")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, "dev-gateway-internal-secret-change-in-prod-2026")
                        .header(InternalGatewayFilter.HEADER_USER_ID, "alice-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/core/chat/conversations/" + convId + "/messages")
                        .param("limit", "201")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, "dev-gateway-internal-secret-change-in-prod-2026")
                        .header(InternalGatewayFilter.HEADER_USER_ID, "alice-1")
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("ChatService sendMessage persists real Conversation + ProcessedMessage in H2 and increments unread")
    void chatServiceSendMessagePersistsWithRealJpa() {
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(i -> i.getArgument(0));

        UserPrincipal alice = UserPrincipal.builder()
                .userId("real-alice-" + UUID.randomUUID())
                .email("alice@chat.com")
                .role("ROLE_USER")
                .build();
        String bobId = "real-bob-" + UUID.randomUUID();
        String idempotencyKey = "real-key-" + UUID.randomUUID();

        var sent = chatService.sendMessage(alice, SendMessageRequest.builder()
                .recipientId(bobId)
                .recipientEmail("bob@chat.com")
                .content("End-to-end JPA test message")
                .idempotencyKey(idempotencyKey)
                .build());

        var retry = chatService.sendMessage(alice, SendMessageRequest.builder()
                .recipientId(bobId)
                .recipientEmail("bob@chat.com")
                .content("Should be deduplicated")
                .idempotencyKey(idempotencyKey)
                .build());

        assertEquals(sent.getId(), retry.getId());
        assertEquals("End-to-end JPA test message", retry.getContent());

        Conversation conv = conversationRepository.findById(sent.getConversationId()).orElseThrow();
        assertEquals(1L, conv.getUnreadCountFor(bobId));
        assertEquals(0L, conv.getUnreadCountFor(alice.getUserId()));
    }
}
