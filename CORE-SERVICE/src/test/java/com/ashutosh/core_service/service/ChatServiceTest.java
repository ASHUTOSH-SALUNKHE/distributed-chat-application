package com.ashutosh.core_service.service;

import com.ashutosh.core_service.dto.ChatMessageDto;
import com.ashutosh.core_service.dto.ConversationDto;
import com.ashutosh.core_service.dto.SendMessageRequest;
import com.ashutosh.core_service.entity.Conversation;
import com.ashutosh.core_service.entity.MessageStatus;
import com.ashutosh.core_service.entity.ProcessedMessage;
import com.ashutosh.core_service.entity.cassandra.ChatMessageCassandra;
import com.ashutosh.core_service.entity.cassandra.MessageKey;
import com.ashutosh.core_service.exception.ResourceNotFoundException;
import com.ashutosh.core_service.kafka.ChatMessageProducer;
import com.ashutosh.core_service.repository.cassandra.ChatMessageCassandraRepository;
import com.ashutosh.core_service.repository.jpa.ConversationRepository;
import com.ashutosh.core_service.repository.jpa.ProcessedMessageRepository;
import com.ashutosh.core_service.security.UserPrincipal;
import com.ashutosh.core_service.websocket.ChatMessageBroadcaster;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private ConversationRepository conversationRepository;

    @Mock
    private ChatMessageCassandraRepository cassandraMessageRepository;

    @Mock
    private ChatMessageProducer chatMessageProducer;

    @Mock
    private ChatMessageBroadcaster chatMessageBroadcaster;

    @Mock
    private ProcessedMessageRepository processedMessageRepository;

    private MeterRegistry meterRegistry;
    private ChatService chatService;

    private UserPrincipal alice;
    private UserPrincipal bob;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        chatService = new ChatService(
                conversationRepository,
                cassandraMessageRepository,
                chatMessageProducer,
                chatMessageBroadcaster,
                processedMessageRepository,
                meterRegistry,
                null
        );

        alice = UserPrincipal.builder()
                .userId("11111111-1111-1111-1111-111111111111")
                .email("alice@chat.com")
                .role("ROLE_USER")
                .build();

        bob = UserPrincipal.builder()
                .userId("22222222-2222-2222-2222-222222222222")
                .email("bob@chat.com")
                .role("ROLE_USER")
                .build();

        ReflectionTestUtils.setField(chatService, "kafkaEnabled", true);
    }

    private Conversation conversationAliceBob(UUID convId) {
        return Conversation.builder()
                .id(convId)
                .participant1Id(alice.getUserId())
                .participant1Email(alice.getEmail())
                .participant2Id(bob.getUserId())
                .participant2Email(bob.getEmail())
                .createdAt(Instant.now().truncatedTo(ChronoUnit.MILLIS))
                .updatedAt(Instant.now().truncatedTo(ChronoUnit.MILLIS))
                .build();
    }

    @Test
    @DisplayName("Successfully send message, persist to Cassandra, increment unread & metrics, and publish to Kafka")
    void testSendMessageSuccess() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);

        when(conversationRepository.findBetweenUsers(alice.getUserId(), bob.getUserId()))
                .thenReturn(Optional.of(conv));
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("Hello Bob! Stored in Apache Cassandra!")
                .build();

        ChatMessageDto response = chatService.sendMessage(alice, request);

        assertNotNull(response);
        assertEquals("Hello Bob! Stored in Apache Cassandra!", response.getContent());
        assertEquals(alice.getUserId(), response.getSenderId());
        assertEquals(bob.getUserId(), response.getRecipientId());
        assertEquals(MessageStatus.SENT, response.getStatus());
        assertEquals(response.getSentAt().truncatedTo(ChronoUnit.MILLIS), response.getSentAt());
        assertEquals(1L, conv.getUnreadCountFor(bob.getUserId()));
        assertEquals(0L, conv.getUnreadCountFor(alice.getUserId()));
        assertEquals(1.0, meterRegistry.counter("chat.messages.sent.total").count());

        verify(cassandraMessageRepository).save(any(ChatMessageCassandra.class));
        verify(conversationRepository).save(conv);
        verify(chatMessageBroadcaster, never()).broadcast(any(), any(), any());
        verify(chatMessageProducer).publishMessageEvent(argThat(event ->
                event.getSenderId().equals(alice.getUserId()) &&
                event.getRecipientId().equals(bob.getUserId()) &&
                event.getContent().equals("Hello Bob! Stored in Apache Cassandra!")));
    }

    @Test
    @DisplayName("Cannot send message to yourself")
    void testSendMessageToSelfThrowsException() {
        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(alice.getUserId())
                .recipientEmail(alice.getEmail())
                .content("Self message")
                .build();

        assertThrows(IllegalArgumentException.class, () -> chatService.sendMessage(alice, request));
    }

    @Test
    @DisplayName("Send with conversationId prevents recipient spoofing")
    void testSendMessagePreventsRecipientSpoofing() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        SendMessageRequest request = SendMessageRequest.builder()
                .conversationId(convId)
                .recipientId("charlie-id")
                .recipientEmail("charlie@chat.com")
                .content("Spoofed recipient attempt")
                .build();

        assertThrows(SecurityException.class, () -> chatService.sendMessage(alice, request));
        verify(cassandraMessageRepository, never()).save(any());
        verify(chatMessageProducer, never()).publishMessageEvent(any());
    }

    @Test
    @DisplayName("Send uses canonical recipient email from Conversation rather than spoofed request email")
    void testSendMessageUsesCanonicalEmailFromConversation() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        SendMessageRequest request = SendMessageRequest.builder()
                .conversationId(convId)
                .recipientId(bob.getUserId())
                .recipientEmail("attacker@evil.com")
                .content("Legit recipient id, wrong email in payload")
                .build();

        ChatMessageDto dto = chatService.sendMessage(alice, request);

        assertEquals("bob@chat.com", dto.getRecipientEmail());
        verify(chatMessageProducer).publishMessageEvent(argThat(e ->
                "bob@chat.com".equals(e.getRecipientEmail())));
    }

    @Test
    @DisplayName("Long message preview is truncated to 1000 chars on Conversation while Cassandra keeps full content")
    void testSendMessageTruncatesConversationPreview() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findBetweenUsers(alice.getUserId(), bob.getUserId()))
                .thenReturn(Optional.of(conv));
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String longContent = "x".repeat(1500);
        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content(longContent)
                .build();

        ChatMessageDto response = chatService.sendMessage(alice, request);

        assertEquals(1500, response.getContent().length());
        assertEquals(1000, conv.getLastMessageContent().length());
    }

    @Test
    @DisplayName("Concurrent conversation creation race catches DataIntegrityViolationException and re-fetches")
    void testGetOrCreateConversationConcurrentRaceRefetches() {
        UUID convId = UUID.randomUUID();
        Conversation existing = conversationAliceBob(convId);

        when(conversationRepository.findBetweenUsers(alice.getUserId(), bob.getUserId()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(conversationRepository.saveAndFlush(any(Conversation.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key uk_conversation_participants"));

        Conversation result = chatService.getOrCreateConversation(
                alice.getUserId(), alice.getEmail(), bob.getUserId(), bob.getEmail());

        assertEquals(convId, result.getId());
        verify(conversationRepository, times(2)).findBetweenUsers(alice.getUserId(), bob.getUserId());
    }

    @Test
    @DisplayName("Retrieve paginated latest messages from Cassandra and return in chronological ASC order")
    void testGetConversationMessagesPaginatedReversedToAsc() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        Instant t1 = Instant.parse("2026-12-01T10:00:00Z");
        Instant t2 = Instant.parse("2026-12-01T10:01:00Z");
        ChatMessageCassandra older = ChatMessageCassandra.builder()
                .key(MessageKey.builder().conversationId(convId).sentAt(t1).messageId(UUID.randomUUID()).build())
                .senderId(alice.getUserId()).recipientId(bob.getUserId()).content("First").status("SENT").build();
        ChatMessageCassandra newer = ChatMessageCassandra.builder()
                .key(MessageKey.builder().conversationId(convId).sentAt(t2).messageId(UUID.randomUUID()).build())
                .senderId(bob.getUserId()).recipientId(alice.getUserId()).content("Second").status("SENT").build();

        // Cassandra returns DESC (newer first)
        when(cassandraMessageRepository.findLatestMessages(convId, 50)).thenReturn(List.of(newer, older));

        List<ChatMessageDto> messages = chatService.getConversationMessages(convId, alice);

        assertEquals(2, messages.size());
        assertEquals("First", messages.get(0).getContent());
        assertEquals("Second", messages.get(1).getContent());
        verify(cassandraMessageRepository).findLatestMessages(convId, 50);
    }

    @Test
    @DisplayName("Retrieve messages before cursor uses findMessagesBefore and reverses to ASC order")
    void testGetConversationMessagesWithBeforeCursor() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        Instant cursor = Instant.parse("2026-12-01T10:05:00Z");
        ChatMessageCassandra m1 = ChatMessageCassandra.builder()
                .key(MessageKey.builder().conversationId(convId).sentAt(cursor.minusSeconds(120)).messageId(UUID.randomUUID()).build())
                .senderId(alice.getUserId()).recipientId(bob.getUserId()).content("Older-1").status("SENT").build();
        ChatMessageCassandra m2 = ChatMessageCassandra.builder()
                .key(MessageKey.builder().conversationId(convId).sentAt(cursor.minusSeconds(60)).messageId(UUID.randomUUID()).build())
                .senderId(alice.getUserId()).recipientId(bob.getUserId()).content("Older-2").status("SENT").build();

        when(cassandraMessageRepository.findMessagesBefore(convId, cursor, 10)).thenReturn(List.of(m2, m1));

        List<ChatMessageDto> messages = chatService.getConversationMessages(convId, alice, 10, cursor);

        assertEquals(2, messages.size());
        assertEquals("Older-1", messages.get(0).getContent());
        assertEquals("Older-2", messages.get(1).getContent());
    }

    @Test
    @DisplayName("Missing conversation throws ResourceNotFoundException")
    void testGetMessagesMissingConversationThrowsNotFound() {
        UUID convId = UUID.randomUUID();
        when(conversationRepository.findById(convId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> chatService.getConversationMessages(convId, alice));
    }

    @Test
    @DisplayName("Non-participant accessing conversation throws SecurityException")
    void testNonParticipantAccessThrowsException() {
        UUID convId = UUID.randomUUID();
        Conversation conv = Conversation.builder()
                .id(convId)
                .participant1Id("userA")
                .participant1Email("userA@chat.com")
                .participant2Id("userB")
                .participant2Email("userB@chat.com")
                .build();

        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        assertThrows(SecurityException.class, () -> chatService.getConversationMessages(convId, alice));
    }

    @Test
    @DisplayName("getUserConversations populates real unread count for caller")
    void testGetUserConversationsPopulatesUnreadCount() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        conv.setParticipant1UnreadCount(3L);
        conv.setParticipant2UnreadCount(1L);

        when(conversationRepository.findAllByParticipant(alice.getUserId())).thenReturn(List.of(conv));

        List<ConversationDto> list = chatService.getUserConversations(alice);

        assertEquals(1, list.size());
        assertEquals(3L, list.get(0).getUnreadCount());
        assertEquals(bob.getUserId(), list.get(0).getOtherParticipantId());
    }

    @Test
    @DisplayName("Mark message as read updates status, decrements unread count, increments metric, and publishes receipt")
    void testMarkMessageAsRead() {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        Instant sentAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        Conversation conv = conversationAliceBob(convId);
        conv.setParticipant2UnreadCount(2L);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        MessageKey key = MessageKey.builder()
                .conversationId(convId)
                .sentAt(sentAt)
                .messageId(msgId)
                .build();

        ChatMessageCassandra msg = ChatMessageCassandra.builder()
                .key(key)
                .senderId(alice.getUserId())
                .senderEmail(alice.getEmail())
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("Read me")
                .status("SENT")
                .build();

        when(cassandraMessageRepository.findById(key)).thenReturn(Optional.of(msg));
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(i -> i.getArgument(0));

        ChatMessageDto result = chatService.markMessageAsRead(convId, sentAt, msgId, bob);

        assertEquals(MessageStatus.READ, result.getStatus());
        assertNotNull(result.getReadAt());
        assertEquals(1L, conv.getUnreadCountFor(bob.getUserId()));
        assertEquals(1.0, meterRegistry.counter("chat.messages.read.total").count());
        verify(conversationRepository).save(conv);
        verify(chatMessageProducer).publishReadReceipt(argThat(event ->
                event.getMessageId().equals(msgId) &&
                event.getConversationId().equals(convId) &&
                event.getRecipientId().equals(bob.getUserId())));
        verify(chatMessageBroadcaster, never()).broadcastReadReceipt(any(), any());
    }

    @Test
    @DisplayName("Mark message as read is idempotent when already READ")
    void testMarkMessageAsReadAlreadyReadIsIdempotent() {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        Instant sentAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Instant readAt = sentAt.plusSeconds(5);

        Conversation conv = conversationAliceBob(convId);
        conv.setParticipant2UnreadCount(1L);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        MessageKey key = MessageKey.builder().conversationId(convId).sentAt(sentAt).messageId(msgId).build();
        ChatMessageCassandra msg = ChatMessageCassandra.builder()
                .key(key)
                .senderId(alice.getUserId())
                .recipientId(bob.getUserId())
                .content("Already read")
                .status("READ")
                .readAt(readAt)
                .build();
        when(cassandraMessageRepository.findById(key)).thenReturn(Optional.of(msg));

        ChatMessageDto result = chatService.markMessageAsRead(convId, sentAt, msgId, bob);

        assertEquals(MessageStatus.READ, result.getStatus());
        assertEquals(1L, conv.getUnreadCountFor(bob.getUserId()));
        verify(cassandraMessageRepository, never()).save(any());
        verify(conversationRepository, never()).save(any());
        verify(chatMessageProducer, never()).publishReadReceipt(any());
    }

    @Test
    @DisplayName("Mark message as read rejects non-participant with SecurityException")
    void testMarkMessageAsReadNonParticipantThrows() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        UserPrincipal charlie = UserPrincipal.builder()
                .userId("charlie-id").email("charlie@chat.com").role("ROLE_USER").build();

        assertThrows(SecurityException.class,
                () -> chatService.markMessageAsRead(convId, Instant.now(), UUID.randomUUID(), charlie));
    }

    @Test
    @DisplayName("Kafka disabled: message is pushed locally and no event is published")
    void testKafkaDisabledFallsBackToLocalBroadcast() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findBetweenUsers(alice.getUserId(), bob.getUserId()))
                .thenReturn(Optional.of(conv));
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(i -> i.getArgument(0));
        ReflectionTestUtils.setField(chatService, "kafkaEnabled", false);

        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("Local fallback")
                .build();

        chatService.sendMessage(alice, request);

        verify(chatMessageBroadcaster).broadcast(any(ChatMessageDto.class), eq(convId), eq(bob.getUserId()));
        verify(chatMessageProducer, never()).publishMessageEvent(any());
    }

    @Test
    @DisplayName("Same sender & idempotency key returns original message without saving again")
    void testIdempotentRetryReturnsOriginalMessage() {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        String key = "client-send-123";
        ProcessedMessage original = ProcessedMessage.builder()
                .idempotencyKey(key)
                .messageId(msgId)
                .conversationId(convId)
                .senderId(alice.getUserId())
                .senderEmail(alice.getEmail())
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("Original")
                .status(MessageStatus.SENT.name())
                .sentAt(Instant.now().truncatedTo(ChronoUnit.MILLIS))
                .build();
        when(processedMessageRepository.findBySenderIdAndIdempotencyKey(alice.getUserId(), key))
                .thenReturn(Optional.of(original));

        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("Retried content that must be ignored")
                .idempotencyKey(key)
                .build();

        ChatMessageDto response = chatService.sendMessage(alice, request);

        assertEquals(msgId, response.getId());
        assertEquals("Original", response.getContent());
        verify(cassandraMessageRepository, never()).save(any());
        verify(chatMessageProducer, never()).publishMessageEvent(any());
    }

    @Test
    @DisplayName("Kafka disabled: read receipt is pushed locally")
    void testKafkaDisabledReadReceiptFallback() {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        Instant sentAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        MessageKey key = MessageKey.builder()
                .conversationId(convId).sentAt(sentAt).messageId(msgId).build();
        ChatMessageCassandra msg = ChatMessageCassandra.builder()
                .key(key)
                .senderId(alice.getUserId())
                .recipientId(bob.getUserId())
                .content("Read me")
                .status("SENT")
                .build();
        when(cassandraMessageRepository.findById(key)).thenReturn(Optional.of(msg));
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(i -> i.getArgument(0));
        ReflectionTestUtils.setField(chatService, "kafkaEnabled", false);

        chatService.markMessageAsRead(convId, sentAt, msgId, bob);

        verify(chatMessageBroadcaster).broadcastReadReceipt(any(ChatMessageDto.class), eq(convId));
        verify(chatMessageProducer, never()).publishReadReceipt(any());
    }

    @Test
    @DisplayName("Losing the idempotency race returns the winner's message without saving")
    void testIdempotencyRaceLoserReturnsOriginal() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findBetweenUsers(alice.getUserId(), bob.getUserId()))
                .thenReturn(Optional.of(conv));

        String key = "race-key";
        ProcessedMessage winner = ProcessedMessage.builder()
                .idempotencyKey(key)
                .messageId(UUID.randomUUID())
                .conversationId(convId)
                .senderId(alice.getUserId())
                .recipientId(bob.getUserId())
                .content("Winner")
                .status(MessageStatus.SENT.name())
                .sentAt(Instant.now().truncatedTo(ChronoUnit.MILLIS))
                .build();
        when(processedMessageRepository.findBySenderIdAndIdempotencyKey(alice.getUserId(), key))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(processedMessageRepository.insertIfAbsent(any(ProcessedMessage.class))).thenReturn(0);

        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("Loser - must not be saved")
                .idempotencyKey(key)
                .build();

        ChatMessageDto response = chatService.sendMessage(alice, request);

        assertEquals("Winner", response.getContent());
        verify(processedMessageRepository).insertIfAbsent(any(ProcessedMessage.class));
        verify(cassandraMessageRepository, never()).save(any());
        verify(chatMessageProducer, never()).publishMessageEvent(any());
    }

    @Test
    @DisplayName("First send with an idempotency key reserves the key atomically")
    void testFirstSendReservesKey() {
        UUID convId = UUID.randomUUID();
        Conversation conv = conversationAliceBob(convId);
        when(conversationRepository.findBetweenUsers(alice.getUserId(), bob.getUserId()))
                .thenReturn(Optional.of(conv));
        when(processedMessageRepository.insertIfAbsent(any(ProcessedMessage.class))).thenReturn(1);
        when(cassandraMessageRepository.save(any(ChatMessageCassandra.class)))
                .thenAnswer(i -> i.getArgument(0));

        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bob.getUserId())
                .recipientEmail(bob.getEmail())
                .content("First send")
                .idempotencyKey("first-key")
                .build();

        ChatMessageDto response = chatService.sendMessage(alice, request);

        assertEquals("First send", response.getContent());
        verify(processedMessageRepository).insertIfAbsent(any(ProcessedMessage.class));
        verify(cassandraMessageRepository).save(any(ChatMessageCassandra.class));
    }
}
