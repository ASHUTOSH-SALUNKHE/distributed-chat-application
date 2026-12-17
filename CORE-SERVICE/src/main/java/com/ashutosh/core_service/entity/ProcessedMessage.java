package com.ashutosh.core_service.entity;

import com.ashutosh.core_service.dto.ChatMessageDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Idempotency ledger in PostgreSQL, scoped per (sender_id, idempotency_key).
 */
@Entity
@Table(
        name = "processed_messages",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_processed_sender_idempotency",
                columnNames = {"sender_id", "idempotency_key"}
        ),
        indexes = @Index(name = "idx_processed_created_at", columnList = "created_at")
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessedMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "idempotency_key", nullable = false, length = 200)
    private String idempotencyKey;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "conversation_id", nullable = false)
    private UUID conversationId;

    @Column(name = "sender_id", nullable = false)
    private String senderId;

    @Column(name = "sender_email")
    private String senderEmail;

    @Column(name = "recipient_id")
    private String recipientId;

    @Column(name = "recipient_email")
    private String recipientEmail;

    @Column(name = "content", length = 4000)
    private String content;

    @Column(name = "status")
    private String status;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public static ProcessedMessage from(ChatMessageDto dto, String idempotencyKey) {
        return ProcessedMessage.builder()
                .idempotencyKey(idempotencyKey)
                .messageId(dto.getId())
                .conversationId(dto.getConversationId())
                .senderId(dto.getSenderId())
                .senderEmail(dto.getSenderEmail())
                .recipientId(dto.getRecipientId())
                .recipientEmail(dto.getRecipientEmail())
                .content(dto.getContent())
                .status(dto.getStatus() != null ? dto.getStatus().name() : MessageStatus.SENT.name())
                .sentAt(dto.getSentAt())
                .createdAt(Instant.now().truncatedTo(ChronoUnit.MILLIS))
                .build();
    }

    public ChatMessageDto toDto() {
        MessageStatus parsed = MessageStatus.SENT;
        if (status != null) {
            try {
                parsed = MessageStatus.valueOf(status);
            } catch (IllegalArgumentException ignored) {
                // fall back to SENT
            }
        }
        return ChatMessageDto.builder()
                .id(messageId)
                .conversationId(conversationId)
                .senderId(senderId)
                .senderEmail(senderEmail)
                .recipientId(recipientId)
                .recipientEmail(recipientEmail)
                .content(content)
                .status(parsed)
                .sentAt(sentAt)
                .build();
    }
}
