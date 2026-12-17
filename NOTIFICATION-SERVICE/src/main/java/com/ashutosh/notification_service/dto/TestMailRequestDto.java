package com.ashutosh.notification_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Validated request payload for triggering a manual test email notification.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TestMailRequestDto {

    private UUID conversationId;

    @Size(max = 255, message = "Recipient ID must not exceed 255 characters")
    private String recipientId;

    @NotBlank(message = "Recipient email is required")
    @Email(message = "Recipient email must be a valid email address")
    @Size(max = 255, message = "Recipient email must not exceed 255 characters")
    private String recipientEmail;

    @NotBlank(message = "Content is required")
    @Size(max = 4000, message = "Content must not exceed 4000 characters")
    private String content;
}
