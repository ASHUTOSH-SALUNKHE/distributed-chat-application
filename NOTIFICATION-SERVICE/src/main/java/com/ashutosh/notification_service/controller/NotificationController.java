package com.ashutosh.notification_service.controller;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.dto.NotificationLog;
import com.ashutosh.notification_service.dto.TestMailRequestDto;
import com.ashutosh.notification_service.security.UserContext;
import com.ashutosh.notification_service.security.UserPrincipal;
import com.ashutosh.notification_service.service.EmailNotificationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * REST endpoints for notification service status, user-scoped delivery history, and test email dispatch.
 */
@Slf4j
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final EmailNotificationService emailNotificationService;

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("service", "NOTIFICATION-SERVICE");
        response.put("status", "UP");
        response.put("timestamp", Instant.now());
        response.put("description", "Notification & Mail microservice actively listening to Kafka chat events.");
        return ResponseEntity.ok(response);
    }

    @GetMapping("/history")
    public ResponseEntity<Map<String, Object>> getHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        UserPrincipal currentUser = requireAuthenticatedUser();
        Page<NotificationLog> logsPage = emailNotificationService.getLogsForUser(currentUser, page, size);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("content", logsPage.getContent());
        response.put("page", logsPage.getNumber());
        response.put("size", logsPage.getSize());
        response.put("totalElements", logsPage.getTotalElements());
        response.put("totalPages", logsPage.getTotalPages());
        response.put("first", logsPage.isFirst());
        response.put("last", logsPage.isLast());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/test-mail")
    public ResponseEntity<Map<String, Object>> testMail(@Valid @RequestBody TestMailRequestDto request) {
        UserPrincipal currentUser = requireAuthenticatedUser();
        if (isBlank(currentUser.getEmail())) {
            throw new SecurityException("Authenticated user email is required to send test notifications.");
        }

        String senderEmail = currentUser.getEmail().trim();
        String targetEmail = request.getRecipientEmail().trim();
        if (!currentUser.isAdmin() && !senderEmail.equalsIgnoreCase(targetEmail)) {
            throw new SecurityException("Access Denied: Non-admin users can only send test notifications to their own email.");
        }

        String recipientId = resolveRecipientId(request, currentUser, senderEmail, targetEmail);
        ChatMessageEvent testEvent = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .conversationId(request.getConversationId())
                .senderId(currentUser.getUserId())
                .senderEmail(senderEmail)
                .recipientId(recipientId)
                .recipientEmail(targetEmail)
                .content(request.getContent())
                .sentAt(Instant.now())
                .build();

        boolean sent = emailNotificationService.sendTestNotification(testEvent);
        if (!sent) {
            Map<String, Object> errorResponse = new LinkedHashMap<>();
            errorResponse.put("success", false);
            errorResponse.put("status", HttpStatus.BAD_GATEWAY.value());
            errorResponse.put("error", HttpStatus.BAD_GATEWAY.getReasonPhrase());
            errorResponse.put("message", "Email failed to send via SMTP. Check notification logs.");
            errorResponse.put("messageId", testEvent.getMessageId());
            errorResponse.put("timestamp", Instant.now());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(errorResponse);
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("success", true);
        response.put("message", "Email sent successfully");
        response.put("messageId", testEvent.getMessageId());
        response.put("senderEmail", testEvent.getSenderEmail());
        response.put("recipientEmail", testEvent.getRecipientEmail());
        response.put("sentAt", testEvent.getSentAt());
        return ResponseEntity.ok(response);
    }

    private UserPrincipal requireAuthenticatedUser() {
        UserPrincipal currentUser = UserContext.get();
        if (currentUser == null || (isBlank(currentUser.getUserId()) && isBlank(currentUser.getEmail()))) {
            throw new SecurityException("Authenticated user context is required.");
        }
        return currentUser;
    }

    private String resolveRecipientId(TestMailRequestDto request,
                                     UserPrincipal currentUser,
                                     String senderEmail,
                                     String targetEmail) {
        if (!isBlank(request.getRecipientId())) {
            return request.getRecipientId().trim();
        }
        if (senderEmail.equalsIgnoreCase(targetEmail)) {
            return currentUser.getUserId();
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
