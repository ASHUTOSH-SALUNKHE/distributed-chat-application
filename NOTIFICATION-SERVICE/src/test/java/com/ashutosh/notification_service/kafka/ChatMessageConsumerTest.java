package com.ashutosh.notification_service.kafka;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.service.EmailNotificationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ChatMessageConsumerTest {

    @Mock
    private EmailNotificationService emailNotificationService;

    @InjectMocks
    private ChatMessageConsumer chatMessageConsumer;

    @Test
    @DisplayName("Delegates valid ChatMessageEvent to EmailNotificationService.processKafkaNotification")
    void consumesValidEvent() {
        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com")
                .content("Hello Bob")
                .sentAt(Instant.now())
                .build();

        chatMessageConsumer.consumeChatMessageEvent(event);

        verify(emailNotificationService).processKafkaNotification(event);
    }

    @Test
    @DisplayName("Skips null tombstone payloads cleanly without calling service")
    void skipsNullTombstone() {
        assertDoesNotThrow(() -> chatMessageConsumer.consumeChatMessageEvent(null));
        verifyNoInteractions(emailNotificationService);
    }

    @Test
    @DisplayName("Does not swallow exceptions from EmailNotificationService so Kafka retries and routes to DLT")
    void propagatesExceptionsForRetryAndDlt() {
        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .senderEmail("alice@chat.com")
                .recipientEmail("bob@chat.com")
                .content("Trigger retry")
                .build();

        doThrow(new MailSendException("SMTP unavailable"))
                .when(emailNotificationService).processKafkaNotification(event);

        assertThrows(MailSendException.class, () -> chatMessageConsumer.consumeChatMessageEvent(event));
    }
}
