package com.ashutosh.notification_service.service;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.dto.NotificationLog;
import com.ashutosh.notification_service.entity.NotificationLogEntity;
import com.ashutosh.notification_service.entity.NotificationStatus;
import com.ashutosh.notification_service.repository.NotificationLogRepository;
import com.ashutosh.notification_service.security.UserPrincipal;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

/**
 * Handles email notification validation, HTML/plain-text rendering, DB-backed idempotency,
 * Micrometer metrics, and user-scoped history queries.
 */
@Slf4j
@Service
public class EmailNotificationService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SUBJECT_LENGTH = 500;
    private static final int MAX_EMAIL_LENGTH = 255;
    private static final int MAX_CONTENT_LENGTH = 4000;
    private static final int MAX_DETAILS_LENGTH = 300;

    private final JavaMailSender javaMailSender;
    private final NotificationLogRepository notificationLogRepository;
    private final Counter sentCounter;
    private final Counter failedCounter;
    private final Counter deduplicatedCounter;

    @Value("${app.mail.from:noreply@chatapp.local}")
    private String senderFromEmail = "noreply@chatapp.local";

    public EmailNotificationService(
            JavaMailSender javaMailSender,
            NotificationLogRepository notificationLogRepository,
            MeterRegistry meterRegistry) {
        this.javaMailSender = javaMailSender;
        this.notificationLogRepository = notificationLogRepository;
        this.sentCounter = Counter.builder("notifications.email.sent.total")
                .description("Total notification emails delivered successfully")
                .register(meterRegistry);
        this.failedCounter = Counter.builder("notifications.email.failed.total")
                .description("Total notification email delivery failures")
                .register(meterRegistry);
        this.deduplicatedCounter = Counter.builder("notifications.email.deduplicated.total")
                .description("Total duplicate notification events skipped via DB idempotency")
                .register(meterRegistry);
    }

    /**
     * Processes a Kafka chat message event. Persists audit status in PostgreSQL, skips duplicates,
     * and rethrows failures so Kafka's error handler can retry or route poison pills to the DLT.
     */
    public void processKafkaNotification(ChatMessageEvent event) {
        if (event == null || event.getMessageId() == null) {
            failedCounter.increment();
            throw new IllegalArgumentException("ChatMessageEvent and messageId must not be null");
        }

        Optional<NotificationLogEntity> existingOpt = notificationLogRepository.findByMessageId(event.getMessageId());
        if (existingOpt.isPresent() && existingOpt.get().getStatus() == NotificationStatus.SENT) {
            log.info("[NOTIFICATION-SERVICE] Skipping already-sent notification for messageId={}", event.getMessageId());
            deduplicatedCounter.increment();
            return;
        }

        String validatedSender;
        String validatedRecipient;
        String content;
        try {
            validatedSender = validateSingleEmail(event.getSenderEmail(), "sender");
            validatedRecipient = validateSingleEmail(event.getRecipientEmail(), "recipient");
            content = validateContent(event.getContent());
        } catch (IllegalArgumentException ex) {
            recordValidationFailure(event, existingOpt.orElse(null), ex);
            throw ex;
        }

        String subject = buildSafeSubject(validatedSender);
        Instant sentAt = event.getSentAt() != null ? event.getSentAt() : Instant.now();

        NotificationLogEntity logEntity = existingOpt.orElseGet(NotificationLogEntity::new);
        logEntity.setMessageId(event.getMessageId());
        logEntity.setConversationId(event.getConversationId());
        logEntity.setSenderId(truncate(event.getSenderId(), MAX_EMAIL_LENGTH));
        logEntity.setSenderEmail(validatedSender);
        logEntity.setRecipientId(truncate(event.getRecipientId(), MAX_EMAIL_LENGTH));
        logEntity.setRecipientEmail(validatedRecipient);
        logEntity.setSubject(subject);
        logEntity.setStatus(NotificationStatus.PENDING);
        logEntity.setDetails("Dispatch in progress");

        try {
            NotificationLogEntity saved = notificationLogRepository.save(logEntity);
            if (saved != null) {
                logEntity = saved;
            }
        } catch (DataIntegrityViolationException ex) {
            Optional<NotificationLogEntity> concurrent = notificationLogRepository.findByMessageId(event.getMessageId());
            if (concurrent.isPresent() && concurrent.get().getStatus() == NotificationStatus.SENT) {
                log.info("[NOTIFICATION-SERVICE] Concurrent duplicate skipped for messageId={}", event.getMessageId());
                deduplicatedCounter.increment();
                return;
            }
            throw ex;
        }

        log.info("[NOTIFICATION-SERVICE] Sending email notification to {} for messageId={}",
                validatedRecipient, event.getMessageId());

        try {
            sendMimeEmail(validatedSender, validatedRecipient, subject, content, sentAt);
            logEntity.setStatus(NotificationStatus.SENT);
            logEntity.setDetails("Delivered via SMTP");
            notificationLogRepository.save(logEntity);
            sentCounter.increment();
            log.info("[NOTIFICATION-SERVICE] Email notification delivered to {} for messageId={}",
                    validatedRecipient, event.getMessageId());
        } catch (MailAuthenticationException ex) {
            markFailed(logEntity, ex);
            throw ex;
        } catch (RuntimeException ex) {
            markFailed(logEntity, ex);
            throw ex;
        } catch (Exception ex) {
            markFailed(logEntity, ex);
            throw new IllegalStateException("Email notification delivery failed: " + sanitizeErrorSummary(ex), ex);
        }
    }

    /**
     * Sends a manual test email notification. Validation errors throw {@link IllegalArgumentException}
     * (400 Bad Request), while SMTP/delivery failures are logged and return {@code false} (502 Bad Gateway).
     */
    public boolean sendTestNotification(ChatMessageEvent event) {
        validateEvent(event);
        try {
            processKafkaNotification(event);
            return true;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[NOTIFICATION-SERVICE] Test email failed for messageId={}: {}",
                    event.getMessageId(), sanitizeErrorSummary(ex));
            return false;
        }
    }

    /**
     * Returns paginated notification logs. Administrators see all logs; standard users see only
     * logs matching their userId or email address.
     */
    public Page<NotificationLog> getLogsForUser(UserPrincipal currentUser, int page, int size) {
        if (currentUser == null) {
            throw new SecurityException("Authenticated user context is required.");
        }
        if (page < 0) {
            throw new IllegalArgumentException("Page index must not be less than zero.");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Page size must be between 1 and " + MAX_PAGE_SIZE + ".");
        }

        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        if (currentUser.isAdmin()) {
            return notificationLogRepository.findAll(pageable).map(NotificationLog::fromEntity);
        }
        return notificationLogRepository
                .findForRecipient(currentUser.getUserId(), currentUser.getEmail(), pageable)
                .map(NotificationLog::fromEntity);
    }

    String buildSafeSubject(String senderEmail) {
        String cleanSender = sanitizeHeaderText(senderEmail);
        String subject = sanitizeHeaderText("New message from " + cleanSender + " on ChatApp");
        return truncate(subject, MAX_SUBJECT_LENGTH);
    }

    String sanitizeHeaderText(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("[\\r\\n\\x00\\p{Cntrl}]+", " ").trim();
    }

    private void validateEvent(ChatMessageEvent event) {
        if (event == null || event.getMessageId() == null) {
            throw new IllegalArgumentException("ChatMessageEvent and messageId must not be null");
        }
        validateSingleEmail(event.getSenderEmail(), "sender");
        validateSingleEmail(event.getRecipientEmail(), "recipient");
        validateContent(event.getContent());
    }

    private String validateSingleEmail(String rawEmail, String fieldName) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new IllegalArgumentException(fieldName + " email must not be blank");
        }
        String trimmed = rawEmail.trim();
        if (trimmed.length() > MAX_EMAIL_LENGTH || containsControlChars(trimmed)) {
            throw new IllegalArgumentException(fieldName + " email contains invalid characters or exceeds length limit");
        }
        try {
            InternetAddress[] parsed = InternetAddress.parse(trimmed, true);
            if (parsed.length != 1) {
                throw new IllegalArgumentException(fieldName + " must contain exactly one valid email address");
            }
            InternetAddress address = new InternetAddress(trimmed, true);
            address.validate();
            return address.getAddress();
        } catch (AddressException ex) {
            throw new IllegalArgumentException("Invalid " + fieldName + " email address", ex);
        }
    }

    private String validateContent(String content) {
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Message content must not be blank");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new IllegalArgumentException("Message content exceeds maximum length of " + MAX_CONTENT_LENGTH);
        }
        return content;
    }

    private void sendMimeEmail(String sender,
                               String recipient,
                               String subject,
                               String content,
                               Instant sentAt) throws MessagingException {
        MimeMessage message = javaMailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());

        String validatedFrom = validateSingleEmail(senderFromEmail, "from");
        helper.setFrom(validatedFrom);
        helper.setTo(recipient);
        helper.setSubject(subject);

        String safeSenderHtml = HtmlUtils.htmlEscape(sender);
        String safeContentHtml = HtmlUtils.htmlEscape(content);
        String safeTimestampHtml = HtmlUtils.htmlEscape(sentAt.toString());

        String plainBody = String.format(
                "Hi there,%n%n%s just sent you a message:%n%n%s%n%nSent at: %s%n%nThis is an automated notification from your ChatApp microservice.",
                sanitizeHeaderText(sender),
                content,
                sentAt
        );

        String htmlBody = String.format("""
                <div style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 20px; border: 1px solid #e0e0e0; border-radius: 8px;">
                    <div style="background-color: #25D366; padding: 15px; border-radius: 6px; text-align: center; color: white;">
                        <h2 style="margin: 0;">ChatApp New Message</h2>
                    </div>
                    <div style="padding: 20px 0;">
                        <p>Hi there,</p>
                        <p><strong>%s</strong> just sent you a message:</p>
                        <blockquote style="background-color: #f9f9f9; border-left: 4px solid #25D366; padding: 12px 16px; margin: 15px 0; font-size: 16px; color: #333;">
                            %s
                        </blockquote>
                        <p style="color: #888; font-size: 12px;">Sent at: %s</p>
                    </div>
                    <div style="border-top: 1px solid #eee; padding-top: 15px; text-align: center; color: #999; font-size: 12px;">
                        This is an automated notification from your ChatApp microservice.
                    </div>
                </div>
                """, safeSenderHtml, safeContentHtml, safeTimestampHtml);

        helper.setText(plainBody, htmlBody);
        javaMailSender.send(message);
    }

    private void recordValidationFailure(ChatMessageEvent event, NotificationLogEntity existing, Exception ex) {
        String safeError = sanitizeErrorSummary(ex);
        log.error("[NOTIFICATION-SERVICE] Invalid notification event for messageId={}: {}",
                event.getMessageId(), safeError);

        NotificationLogEntity logEntity = existing != null ? existing : new NotificationLogEntity();
        logEntity.setMessageId(event.getMessageId());
        logEntity.setConversationId(event.getConversationId());
        logEntity.setSenderId(truncate(event.getSenderId(), MAX_EMAIL_LENGTH));
        logEntity.setSenderEmail(truncate(sanitizeHeaderText(event.getSenderEmail()), MAX_EMAIL_LENGTH));
        logEntity.setRecipientId(truncate(event.getRecipientId(), MAX_EMAIL_LENGTH));
        String safeRecipient = sanitizeHeaderText(event.getRecipientEmail());
        logEntity.setRecipientEmail(safeRecipient.isEmpty() ? "invalid" : truncate(safeRecipient, MAX_EMAIL_LENGTH));
        logEntity.setSubject(buildSafeSubject(event.getSenderEmail() != null ? event.getSenderEmail() : "unknown"));
        logEntity.setStatus(NotificationStatus.FAILED);
        logEntity.setDetails(safeError);

        try {
            notificationLogRepository.save(logEntity);
        } catch (Exception persistenceEx) {
            log.warn("[NOTIFICATION-SERVICE] Could not persist validation failure log for messageId={}: {}",
                    event.getMessageId(), persistenceEx.getMessage());
        }
        failedCounter.increment();
    }

    private void markFailed(NotificationLogEntity logEntity, Exception ex) {
        String safeError = sanitizeErrorSummary(ex);
        log.error("[NOTIFICATION-SERVICE] Failed to send email for messageId={} to {}: {}",
                logEntity.getMessageId(), logEntity.getRecipientEmail(), safeError);
        logEntity.setStatus(NotificationStatus.FAILED);
        logEntity.setDetails(safeError);
        try {
            notificationLogRepository.save(logEntity);
        } catch (Exception persistenceEx) {
            log.warn("[NOTIFICATION-SERVICE] Could not persist failure status for messageId={}: {}",
                    logEntity.getMessageId(), persistenceEx.getMessage());
        }
        failedCounter.increment();
    }

    private String sanitizeErrorSummary(Throwable ex) {
        String type = ex.getClass().getSimpleName();
        String message = ex.getMessage() != null ? ex.getMessage() : "No detail provided";
        String cleaned = (type + ": " + message).replaceAll("[\\r\\n\\t\\x00\\p{Cntrl}]+", " ").trim();
        return truncate(cleaned, MAX_DETAILS_LENGTH);
    }

    private boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '\r' || ch == '\n' || ch == '\0' || Character.isISOControl(ch)) {
                return true;
            }
        }
        return false;
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        if (value.length() <= maxLength) {
            return value;
        }
        if (maxLength <= 3) {
            return value.substring(0, maxLength);
        }
        return value.substring(0, maxLength - 3) + "...";
    }
}
