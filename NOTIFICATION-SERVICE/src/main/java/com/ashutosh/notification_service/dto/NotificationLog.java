package com.ashutosh.notification_service.dto;

import com.ashutosh.notification_service.entity.NotificationLogEntity;
import com.ashutosh.notification_service.entity.NotificationStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * External API representation of a notification delivery log entry.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationLog {
    private UUID id;
    private UUID messageId;
    private UUID conversationId;
    private String senderId;
    private String senderEmail;
    private String recipientId;
    private String recipientEmail;
    private String subject;
    private NotificationStatus status;
    private String details;
    private Instant timestamp;
    private Instant updatedAt;

    public static NotificationLog fromEntity(NotificationLogEntity entity) {
        if (entity == null) {
            return null;
        }
        return NotificationLog.builder()
                .id(entity.getId())
                .messageId(entity.getMessageId())
                .conversationId(entity.getConversationId())
                .senderId(entity.getSenderId())
                .senderEmail(entity.getSenderEmail())
                .recipientId(entity.getRecipientId())
                .recipientEmail(entity.getRecipientEmail())
                .subject(entity.getSubject())
                .status(entity.getStatus())
                .details(sanitizeDetails(entity.getDetails()))
                .timestamp(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    public static String sanitizeDetails(String rawDetails) {
        if (rawDetails == null) {
            return null;
        }
        String cleaned = rawDetails.replaceAll("[\\r\\n\\t\\x00\\p{Cntrl}]+", " ").trim();
        if (cleaned.length() > 300) {
            return cleaned.substring(0, 297) + "...";
        }
        return cleaned;
    }
}
