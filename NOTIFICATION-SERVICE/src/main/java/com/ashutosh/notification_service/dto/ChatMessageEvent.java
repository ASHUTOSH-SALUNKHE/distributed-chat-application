package com.ashutosh.notification_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * Chat message event payload consumed from Kafka topic 'chat-messages'.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageEvent implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Message ID is required")
    private UUID messageId;

    private UUID conversationId;

    @Size(max = 255, message = "Sender ID must not exceed 255 characters")
    private String senderId;

    @NotBlank(message = "Sender email is required")
    @Email(message = "Sender email must be a valid email address")
    @Size(max = 255, message = "Sender email must not exceed 255 characters")
    private String senderEmail;

    @Size(max = 255, message = "Recipient ID must not exceed 255 characters")
    private String recipientId;

    @NotBlank(message = "Recipient email is required")
    @Email(message = "Recipient email must be a valid email address")
    @Size(max = 255, message = "Recipient email must not exceed 255 characters")
    private String recipientEmail;

    @NotBlank(message = "Content is required")
    @Size(max = 4000, message = "Content must not exceed 4000 characters")
    private String content;

    private Instant sentAt;
}
