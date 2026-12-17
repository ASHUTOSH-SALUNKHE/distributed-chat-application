package com.ashutosh.core_service.service;

import com.ashutosh.core_service.dto.*;
import com.ashutosh.core_service.entity.Conversation;
import com.ashutosh.core_service.entity.MessageStatus;
import com.ashutosh.core_service.entity.ProcessedMessage;
import com.ashutosh.core_service.entity.cassandra.ChatMessageCassandra;
import com.ashutosh.core_service.entity.cassandra.MessageKey;
import com.ashutosh.core_service.exception.ResourceNotFoundException;
import com.ashutosh.core_service.kafka.ChatMessageEvent;
import com.ashutosh.core_service.kafka.ChatMessageProducer;
import com.ashutosh.core_service.kafka.MessageReadEvent;
import com.ashutosh.core_service.repository.cassandra.ChatMessageCassandraRepository;
import com.ashutosh.core_service.repository.jpa.ConversationRepository;
import com.ashutosh.core_service.repository.jpa.ProcessedMessageRepository;
import com.ashutosh.core_service.security.UserPrincipal;
import com.ashutosh.core_service.websocket.ChatMessageBroadcaster;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChatService {

    public static final int DEFAULT_PAGE_LIMIT = 50;
    public static final int MAX_PAGE_LIMIT = 200;
    private static final int MAX_PREVIEW_LENGTH = 1000;

    private static final String METRIC_MESSAGES_SENT = "chat.messages.sent.total";
    private static final String METRIC_MESSAGES_READ = "chat.messages.read.total";
    private static final String METRIC_CONVERSATIONS_CREATED = "chat.conversations.created.total";

    private final ConversationRepository conversationRepository;
    private final ChatMessageCassandraRepository cassandraMessageRepository;
    private final ChatMessageProducer chatMessageProducer;
    private final ChatMessageBroadcaster chatMessageBroadcaster;
    private final ProcessedMessageRepository processedMessageRepository;
    private final MeterRegistry meterRegistry;
    private final ObjectProvider<PlatformTransactionManager> transactionManagerProvider;

    @Value("${kafka.enabled:true}")
    private boolean kafkaEnabled;

    /**
     * Resolves an existing conversation or creates a new one between two users in PostgreSQL.
     * Handles concurrent creation races safely using REQUIRES_NEW + re-fetch on unique constraint violation.
     */
    @Transactional
    public Conversation getOrCreateConversation(String user1Id, String user1Email, String user2Id, String user2Email) {
        if (Objects.equals(user1Id, user2Id)) {
            throw new IllegalArgumentException("Cannot create a conversation with yourself");
        }

        return conversationRepository.findBetweenUsers(user1Id, user2Id)
                .orElseGet(() -> createConversationSafely(user1Id, user1Email, user2Id, user2Email));
    }

    private Conversation createConversationSafely(String user1Id, String user1Email, String user2Id, String user2Email) {
        log.info("[ChatService] Creating new conversation in Postgres between {} and {}", user1Email, user2Email);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        boolean p1First = user1Id.compareTo(user2Id) <= 0;
        Conversation newConv = Conversation.builder()
                .participant1Id(p1First ? user1Id : user2Id)
                .participant1Email(p1First ? user1Email : user2Email)
                .participant2Id(p1First ? user2Id : user1Id)
                .participant2Email(p1First ? user2Email : user1Email)
                .createdAt(now)
                .updatedAt(now)
                .build();

        try {
            Conversation saved = persistConversationInNewTxIfAvailable(newConv);
            incrementMetric(METRIC_CONVERSATIONS_CREATED);
            return saved;
        } catch (DataIntegrityViolationException ex) {
            log.info("[ChatService] Concurrent conversation creation detected between {} and {} - re-fetching",
                    user1Id, user2Id);
            return conversationRepository.findBetweenUsers(user1Id, user2Id)
                    .orElseThrow(() -> ex);
        }
    }

    private Conversation persistConversationInNewTxIfAvailable(Conversation newConv) {
        PlatformTransactionManager txManager = transactionManagerProvider != null
                ? transactionManagerProvider.getIfAvailable()
                : null;
        if (txManager != null) {
            TransactionTemplate requiresNew = new TransactionTemplate(txManager);
            requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            return requiresNew.execute(status -> conversationRepository.saveAndFlush(newConv));
        }
        return conversationRepository.saveAndFlush(newConv);
    }

    /**
     * Stores the chat message into Apache Cassandra (high throughput append writes),
     * updates the conversation summary and unread count in PostgreSQL, then publishes
     * to Kafka after commit so every instance can fan out to its connected WebSocket clients.
     */
    @Transactional
    public ChatMessageDto sendMessage(UserPrincipal sender, SendMessageRequest request) {
        String senderId = sender.getUserId();
        String senderEmail = sender.getEmail();
        String recipientId = request.getRecipientId();
        String recipientEmail = request.getRecipientEmail();

        if (Objects.equals(senderId, recipientId)) {
            throw new IllegalArgumentException("You cannot send messages to yourself");
        }
        if (!StringUtils.hasText(request.getContent())) {
            throw new IllegalArgumentException("Message content cannot be empty");
        }

        // 0. Idempotency scoped by senderId: a retry with the same key returns the original message
        String idempotencyKey = request.getIdempotencyKey();
        if (StringUtils.hasText(idempotencyKey)) {
            var prior = processedMessageRepository.findBySenderIdAndIdempotencyKey(senderId, idempotencyKey);
            if (prior.isPresent()) {
                log.info("[ChatService] Duplicate send for sender '{}' and idempotency key '{}' - returning original message",
                        senderId, idempotencyKey);
                return prior.get().toDto();
            }
        }

        // 1. Resolve conversation metadata from PostgreSQL and validate participant/recipient integrity
        Conversation conversation;
        if (request.getConversationId() != null) {
            conversation = conversationRepository.findById(request.getConversationId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Conversation not found with ID: " + request.getConversationId()));
            if (!conversation.hasParticipant(senderId)) {
                throw new SecurityException("You are not a participant in this conversation");
            }
            String expectedRecipientId = conversation.getOtherParticipantId(senderId);
            if (!Objects.equals(expectedRecipientId, recipientId)) {
                throw new SecurityException("Recipient does not match conversation participant");
            }
        } else {
            conversation = getOrCreateConversation(senderId, senderEmail, recipientId, recipientEmail);
        }

        String canonicalRecipientEmail = conversation.getOtherParticipantEmail(senderId);
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UUID messageId = UUID.randomUUID();
        String trimmedContent = request.getContent().trim();

        // 1b. Atomically claim the (senderId, idempotencyKey) pair
        if (StringUtils.hasText(idempotencyKey)) {
            ChatMessageDto pending = ChatMessageDto.builder()
                    .id(messageId)
                    .conversationId(conversation.getId())
                    .senderId(senderId)
                    .senderEmail(senderEmail)
                    .recipientId(recipientId)
                    .recipientEmail(canonicalRecipientEmail)
                    .content(trimmedContent)
                    .status(MessageStatus.SENT)
                    .sentAt(now)
                    .build();

            ProcessedMessage reservation = ProcessedMessage.from(pending, idempotencyKey);
            reservation.setId(UUID.randomUUID());

            if (processedMessageRepository.insertIfAbsent(reservation) == 0) {
                log.info("[ChatService] Lost idempotency race for sender '{}' and key '{}' - returning original message",
                        senderId, idempotencyKey);
                return processedMessageRepository.findBySenderIdAndIdempotencyKey(senderId, idempotencyKey)
                        .map(ProcessedMessage::toDto)
                        .orElseThrow(() -> new IllegalStateException(
                                "Idempotency key was claimed but no message record found: " + idempotencyKey));
            }
        }

        // 2. Persist message in Apache Cassandra (wide-column fast append)
        MessageKey key = MessageKey.builder()
                .conversationId(conversation.getId())
                .sentAt(now)
                .messageId(messageId)
                .build();

        ChatMessageCassandra cassandraMessage = ChatMessageCassandra.builder()
                .key(key)
                .senderId(senderId)
                .senderEmail(senderEmail)
                .recipientId(recipientId)
                .recipientEmail(canonicalRecipientEmail)
                .content(trimmedContent)
                .status(MessageStatus.SENT.name())
                .build();

        cassandraMessage = cassandraMessageRepository.save(cassandraMessage);

        // 3. Update conversation preview and recipient unread count in PostgreSQL
        String preview = trimmedContent.length() > MAX_PREVIEW_LENGTH
                ? trimmedContent.substring(0, MAX_PREVIEW_LENGTH)
                : trimmedContent;
        conversation.setLastMessageContent(preview);
        conversation.setLastMessageTimestamp(now);
        conversation.setUpdatedAt(now);
        conversation.incrementUnreadFor(recipientId);
        conversationRepository.save(conversation);

        incrementMetric(METRIC_MESSAGES_SENT);

        ChatMessageDto dto = ChatMessageDto.fromCassandraEntity(cassandraMessage);

        // 4. Publish to Apache Kafka after transaction commit (or immediately if no active sync)
        UUID conversationId = conversation.getId();
        if (kafkaEnabled) {
            ChatMessageEvent event = ChatMessageEvent.builder()
                    .messageId(messageId)
                    .conversationId(conversationId)
                    .senderId(senderId)
                    .senderEmail(senderEmail)
                    .recipientId(recipientId)
                    .recipientEmail(canonicalRecipientEmail)
                    .content(cassandraMessage.getContent())
                    .sentAt(now)
                    .build();

            runAfterCommitOrNow(() -> chatMessageProducer.publishMessageEvent(event));
        } else {
            runAfterCommitOrNow(() -> {
                chatMessageBroadcaster.broadcast(dto, conversationId, recipientId);
                log.warn("[ChatService] Kafka is disabled: delivered via local WebSocket only; offline users will NOT be notified");
            });
        }

        log.info("[ChatService Cassandra] Message {} saved to Cassandra partition {}", messageId, conversationId);
        return dto;
    }

    public List<ChatMessageDto> getConversationMessages(UUID conversationId, UserPrincipal currentUser) {
        return getConversationMessages(conversationId, currentUser, DEFAULT_PAGE_LIMIT, null);
    }

    /**
     * Reads paginated chat messages from Cassandra partition and returns them in chronological ASC order.
     */
    @Transactional(readOnly = true)
    public List<ChatMessageDto> getConversationMessages(UUID conversationId,
                                                      UserPrincipal currentUser,
                                                      int limit,
                                                      Instant before) {
        if (limit < 1 || limit > MAX_PAGE_LIMIT) {
            throw new IllegalArgumentException("Limit must be between 1 and " + MAX_PAGE_LIMIT);
        }

        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found with ID: " + conversationId));

        if (!conversation.hasParticipant(currentUser.getUserId())) {
            throw new SecurityException("Access Denied: You are not a participant in this conversation");
        }

        List<ChatMessageCassandra> descending = (before == null)
                ? cassandraMessageRepository.findLatestMessages(conversationId, limit)
                : cassandraMessageRepository.findMessagesBefore(conversationId, before, limit);

        List<ChatMessageDto> chronological = new ArrayList<>(descending.size());
        for (int i = descending.size() - 1; i >= 0; i--) {
            chronological.add(ChatMessageDto.fromCassandraEntity(descending.get(i)));
        }
        return chronological;
    }

    /**
     * Lists all conversations that the current authenticated user participates in (from PostgreSQL).
     */
    @Transactional(readOnly = true)
    public List<ConversationDto> getUserConversations(UserPrincipal currentUser) {
        String userId = currentUser.getUserId();
        List<Conversation> conversations = conversationRepository.findAllByParticipant(userId);

        return conversations.stream()
                .map(conv -> ConversationDto.fromEntity(conv, userId, conv.getUnreadCountFor(userId)))
                .collect(Collectors.toList());
    }

    /**
     * Mark a message as read in Cassandra, decrement unread count in PostgreSQL, and publish receipt.
     */
    @Transactional
    public ChatMessageDto markMessageAsRead(UUID conversationId,
                                            Instant sentAt,
                                            UUID messageId,
                                            UserPrincipal currentUser) {
        Conversation conversation = conversationRepository.findById(conversationId)
                .orElseThrow(() -> new ResourceNotFoundException("Conversation not found with ID: " + conversationId));

        if (!conversation.hasParticipant(currentUser.getUserId())) {
            throw new SecurityException("Access Denied: You are not a participant in this conversation");
        }

        ChatMessageCassandra message = findMessageByKey(conversationId, sentAt, messageId)
                .orElseThrow(() -> new ResourceNotFoundException("Message not found with ID: " + messageId));

        if (!Objects.equals(message.getRecipientId(), currentUser.getUserId())) {
            throw new SecurityException("Only the recipient can mark a message as read");
        }

        // Idempotent: skip update & event publication if already marked READ
        if (MessageStatus.READ.name().equalsIgnoreCase(message.getStatus())) {
            log.debug("[ChatService] Message {} already marked READ - skipping duplicate update", messageId);
            return ChatMessageDto.fromCassandraEntity(message);
        }

        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        message.setStatus(MessageStatus.READ.name());
        message.setReadAt(now);
        message = cassandraMessageRepository.save(message);

        conversation.decrementUnreadFor(currentUser.getUserId());
        conversationRepository.save(conversation);

        incrementMetric(METRIC_MESSAGES_READ);

        ChatMessageDto dto = ChatMessageDto.fromCassandraEntity(message);

        if (kafkaEnabled) {
            MessageReadEvent event = MessageReadEvent.builder()
                    .messageId(messageId)
                    .conversationId(conversationId)
                    .senderId(message.getSenderId())
                    .recipientId(message.getRecipientId())
                    .readAt(message.getReadAt())
                    .build();
            runAfterCommitOrNow(() -> chatMessageProducer.publishReadReceipt(event));
        } else {
            runAfterCommitOrNow(() -> {
                chatMessageBroadcaster.broadcastReadReceipt(dto, conversationId);
                log.warn("[ChatService] Kafka is disabled: read receipt delivered via local WebSocket only");
            });
        }

        return dto;
    }

    private Optional<ChatMessageCassandra> findMessageByKey(UUID conversationId, Instant sentAt, UUID messageId) {
        MessageKey exactKey = MessageKey.builder()
                .conversationId(conversationId)
                .sentAt(sentAt)
                .messageId(messageId)
                .build();
        Optional<ChatMessageCassandra> found = cassandraMessageRepository.findById(exactKey);
        if (found.isPresent() || sentAt == null) {
            return found;
        }
        Instant truncatedSentAt = sentAt.truncatedTo(ChronoUnit.MILLIS);
        if (!truncatedSentAt.equals(sentAt)) {
            MessageKey millisKey = MessageKey.builder()
                    .conversationId(conversationId)
                    .sentAt(truncatedSentAt)
                    .messageId(messageId)
                    .build();
            return cassandraMessageRepository.findById(millisKey);
        }
        return Optional.empty();
    }

    private void runAfterCommitOrNow(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private void incrementMetric(String metricName) {
        if (meterRegistry != null) {
            meterRegistry.counter(metricName).increment();
        }
    }
}
