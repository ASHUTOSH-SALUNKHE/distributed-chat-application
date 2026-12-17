package com.ashutosh.core_service.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Event published to Kafka whenever a new chat message is sent.
 * Consumed by NOTIFICATION-SERVICE to deliver email/push notifications to the recipient.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageEvent implements Serializable {
    private UUID messageId;
    private UUID conversationId;
    private String senderId;
    private String senderEmail;
    private String recipientId;
    private String recipientEmail;
    private String content;
    private Instant sentAt;
}
