package com.ashutosh.core_service.dto;

import com.ashutosh.core_service.entity.MessageStatus;
import com.ashutosh.core_service.entity.cassandra.ChatMessageCassandra;
import com.ashutosh.core_service.kafka.ChatMessageEvent;
import com.ashutosh.core_service.kafka.MessageReadEvent;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageDto {
    private UUID id;
    private UUID conversationId;
    private String senderId;
    private String senderEmail;
    private String recipientId;
    private String recipientEmail;
    private String content;
    private MessageStatus status;
    private Instant sentAt;
    private Instant readAt;

    /** Rebuilds a DTO from the Kafka event (used for fan-out and publish-failure fallback). */
    public static ChatMessageDto fromKafkaEvent(ChatMessageEvent event) {
        return ChatMessageDto.builder()
                .id(event.getMessageId())
                .conversationId(event.getConversationId())
                .senderId(event.getSenderId())
                .senderEmail(event.getSenderEmail())
                .recipientId(event.getRecipientId())
                .recipientEmail(event.getRecipientEmail())
                .content(event.getContent())
                .status(MessageStatus.SENT)
                .sentAt(event.getSentAt())
                .build();
    }

    /** Rebuilds the minimal DTO a client needs to render a read receipt. */
    public static ChatMessageDto fromReadEvent(MessageReadEvent event) {
        return ChatMessageDto.builder()
                .id(event.getMessageId())
                .conversationId(event.getConversationId())
                .senderId(event.getSenderId())
                .recipientId(event.getRecipientId())
                .status(MessageStatus.READ)
                .readAt(event.getReadAt())
                .build();
    }

    public static ChatMessageDto fromCassandraEntity(ChatMessageCassandra entity) {
        MessageStatus msgStatus = MessageStatus.SENT;
        if (entity.getStatus() != null) {
            try {
                msgStatus = MessageStatus.valueOf(entity.getStatus());
            } catch (Exception ignored) {
            }
        }

        return ChatMessageDto.builder()
                .id(entity.getMessageId())
                .conversationId(entity.getConversationId())
                .senderId(entity.getSenderId())
                .senderEmail(entity.getSenderEmail())
                .recipientId(entity.getRecipientId())
                .recipientEmail(entity.getRecipientEmail())
                .content(entity.getContent())
                .status(msgStatus)
                .sentAt(entity.getSentAt())
                .readAt(entity.getReadAt())
                .build();
    }
}
