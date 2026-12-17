package com.ashutosh.core_service.kafka;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Event published when a recipient marks a message as READ.
 * Consumed by every CORE-SERVICE instance so read receipts reach users connected
 * to any instance (the in-memory STOMP broker is local to one JVM).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageReadEvent implements Serializable {
    private UUID messageId;
    private UUID conversationId;
    private String senderId;
    private String recipientId;
    private Instant readAt;
}
