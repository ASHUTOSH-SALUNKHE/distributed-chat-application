package com.ashutosh.notification_service.service;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.dto.NotificationLog;
import com.ashutosh.notification_service.entity.NotificationLogEntity;
import com.ashutosh.notification_service.entity.NotificationStatus;
import com.ashutosh.notification_service.repository.NotificationLogRepository;
import com.ashutosh.notification_service.security.UserPrincipal;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailNotificationServiceTest {

    @Mock
    private JavaMailSender javaMailSender;

    @Mock
    private NotificationLogRepository notificationLogRepository;

    private SimpleMeterRegistry meterRegistry;
    private EmailNotificationService emailNotificationService;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        emailNotificationService = new EmailNotificationService(javaMailSender, notificationLogRepository, meterRegistry);
        ReflectionTestUtils.setField(emailNotificationService, "senderFromEmail", "noreply@chatapp.local");
    }

    @Test
    @DisplayName("Sends multipart HTML + plain-text email with escaped HTML and persists SENT status")
    void processKafkaNotificationSuccessEscapesHtmlAndPersistsSent() throws Exception {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(mimeMessage);
        when(notificationLogRepository.findByMessageId(any(UUID.class))).thenReturn(Optional.empty());
        List<NotificationStatus> persistedStatuses = new ArrayList<>();
        when(notificationLogRepository.save(any(NotificationLogEntity.class))).thenAnswer(inv -> {
            NotificationLogEntity entity = inv.getArgument(0);
            persistedStatuses.add(entity.getStatus());
            return entity;
        });

        UUID messageId = UUID.randomUUID();
        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(messageId)
                .conversationId(UUID.randomUUID())
                .senderId("user-1")
                .senderEmail("alice@chat.com")
                .recipientId("user-2")
                .recipientEmail("bob@chat.com")
                .content("<script>alert('xss')</script> Hello Bob!")
                .sentAt(Instant.now())
                .build();

        emailNotificationService.processKafkaNotification(event);

        ArgumentCaptor<MimeMessage> messageCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender).send(messageCaptor.capture());

        MimeMessage sentMessage = messageCaptor.getValue();
        String bodyContent = extractAllText(sentMessage);
        assertTrue(bodyContent.contains("&lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt;"),
                "HTML part must escape script tags");
        assertEquals(List.of(NotificationStatus.PENDING, NotificationStatus.SENT), persistedStatuses);
        assertEquals(1.0, meterRegistry.counter("notifications.email.sent.total").count());
        assertEquals(0.0, meterRegistry.counter("notifications.email.failed.total").count());
    }

    @Test
    @DisplayName("DB-backed idempotency skips duplicate already-SENT messageId and increments deduplicated counter")
    void processKafkaNotificationSkipsAlreadySentMessage() {
        UUID messageId = UUID.randomUUID();
        NotificationLogEntity existingSent = NotificationLogEntity.builder()
                .id(UUID.randomUUID())
                .messageId(messageId)
                .recipientEmail("bob@chat.com")
                .subject("New message from alice@chat.com on ChatApp")
                .status(NotificationStatus.SENT)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        when(notificationLogRepository.findByMessageId(messageId)).thenReturn(Optional.of(existingSent));

        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(messageId)
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com")
                .content("Duplicate delivery")
                .build();

        emailNotificationService.processKafkaNotification(event);

        verifyNoInteractions(javaMailSender);
        verify(notificationLogRepository, never()).save(any());
        assertEquals(1.0, meterRegistry.counter("notifications.email.deduplicated.total").count());
        assertEquals(0.0, meterRegistry.counter("notifications.email.sent.total").count());
    }

    @Test
    @DisplayName("processKafkaNotification rethrows transient MailSendException and persists FAILED status")
    void processKafkaNotificationRethrowsTransientException() {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(mimeMessage);
        when(notificationLogRepository.findByMessageId(any(UUID.class))).thenReturn(Optional.empty());
        when(notificationLogRepository.save(any(NotificationLogEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new MailSendException("SMTP timeout\r\nmultiline")).when(javaMailSender).send(any(MimeMessage.class));

        UUID messageId = UUID.randomUUID();
        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(messageId)
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com")
                .content("Retry me")
                .build();

        assertThrows(MailSendException.class, () -> emailNotificationService.processKafkaNotification(event));

        ArgumentCaptor<NotificationLogEntity> savedCaptor = ArgumentCaptor.forClass(NotificationLogEntity.class);
        verify(notificationLogRepository, times(2)).save(savedCaptor.capture());
        NotificationLogEntity finalEntity = savedCaptor.getAllValues().get(1);
        assertEquals(NotificationStatus.FAILED, finalEntity.getStatus());
        assertFalse(finalEntity.getDetails().contains("\n"));
        assertFalse(finalEntity.getDetails().contains("\r"));
        assertEquals(1.0, meterRegistry.counter("notifications.email.failed.total").count());
    }

    @Test
    @DisplayName("processKafkaNotification rethrows MailAuthenticationException as non-retryable")
    void processKafkaNotificationRethrowsMailAuthenticationException() {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(mimeMessage);
        when(notificationLogRepository.findByMessageId(any(UUID.class))).thenReturn(Optional.empty());
        when(notificationLogRepository.save(any(NotificationLogEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new MailAuthenticationException("Invalid SMTP credentials")).when(javaMailSender).send(any(MimeMessage.class));

        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com")
                .content("Auth failure test")
                .build();

        assertThrows(MailAuthenticationException.class, () -> emailNotificationService.processKafkaNotification(event));
        assertEquals(1.0, meterRegistry.counter("notifications.email.failed.total").count());
    }

    @Test
    @DisplayName("sendTestNotification returns false on SMTP failure instead of throwing")
    void sendTestNotificationReturnsFalseOnSmtpFailure() {
        MimeMessage mimeMessage = new MimeMessage(Session.getInstance(new Properties()));
        when(javaMailSender.createMimeMessage()).thenReturn(mimeMessage);
        when(notificationLogRepository.findByMessageId(any(UUID.class))).thenReturn(Optional.empty());
        when(notificationLogRepository.save(any(NotificationLogEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        doThrow(new RuntimeException("SMTP connection failed")).when(javaMailSender).send(any(MimeMessage.class));

        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com")
                .content("Test message")
                .build();

        boolean sent = emailNotificationService.sendTestNotification(event);

        assertFalse(sent);
        assertEquals(1.0, meterRegistry.counter("notifications.email.failed.total").count());
    }

    @Test
    @DisplayName("Rejects multi-address or CRLF-injected email addresses before calling SMTP")
    void rejectsInvalidOrMultiRecipientEmails() {
        ChatMessageEvent multiRecipient = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com, eve@evil.com")
                .content("Hello")
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> emailNotificationService.processKafkaNotification(multiRecipient));

        ChatMessageEvent crlfRecipient = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com\r\nBcc: eve@evil.com")
                .content("Hello")
                .build();

        assertThrows(IllegalArgumentException.class,
                () -> emailNotificationService.processKafkaNotification(crlfRecipient));

        verifyNoInteractions(javaMailSender);
    }

    @Test
    @DisplayName("Sanitizes CR, LF, NUL, and control characters from subject header")
    void sanitizeHeaderTextStripsControlChars() {
        String subject = emailNotificationService.buildSafeSubject("alice\r\n\0\t@chat.com");
        assertFalse(subject.contains("\r"));
        assertFalse(subject.contains("\n"));
        assertFalse(subject.contains("\0"));
        assertFalse(subject.contains("\t"));
    }

    @Test
    @DisplayName("getLogsForUser enforces admin vs user-scoped repository queries")
    void getLogsForUserScopesQueriesByRole() {
        NotificationLogEntity entity = NotificationLogEntity.builder()
                .id(UUID.randomUUID())
                .messageId(UUID.randomUUID())
                .recipientId("user-2")
                .recipientEmail("bob@chat.com")
                .subject("New message")
                .status(NotificationStatus.SENT)
                .details("Line1\nLine2")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(notificationLogRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity)));
        when(notificationLogRepository.findForRecipient(eq("user-2"), eq("bob@chat.com"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity)));

        UserPrincipal admin = UserPrincipal.builder().userId("admin-1").email("admin@chat.com").role("ROLE_ADMIN").build();
        Page<NotificationLog> adminPage = emailNotificationService.getLogsForUser(admin, 0, 20);
        assertEquals(1, adminPage.getTotalElements());
        assertEquals("Line1 Line2", adminPage.getContent().get(0).getDetails());
        verify(notificationLogRepository).findAll(any(Pageable.class));

        UserPrincipal user = UserPrincipal.builder().userId("user-2").email("bob@chat.com").role("ROLE_USER").build();
        Page<NotificationLog> userPage = emailNotificationService.getLogsForUser(user, 0, 20);
        assertEquals(1, userPage.getTotalElements());
        verify(notificationLogRepository).findForRecipient(eq("user-2"), eq("bob@chat.com"), any(Pageable.class));
    }

    private String extractAllText(MimeMessage mimeMessage) throws Exception {
        StringBuilder sb = new StringBuilder();
        collectText(mimeMessage.getContent(), sb);
        return sb.toString();
    }

    private void collectText(Object content, StringBuilder sb) throws Exception {
        if (content instanceof String text) {
            sb.append(text);
        } else if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart part = multipart.getBodyPart(i);
                collectText(part.getContent(), sb);
            }
        }
    }
}
