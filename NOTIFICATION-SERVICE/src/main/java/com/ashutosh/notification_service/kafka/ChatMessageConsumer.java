package com.ashutosh.notification_service.kafka;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import com.ashutosh.notification_service.service.EmailNotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Kafka consumer listening for new chat message events published by CORE-SERVICE.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "kafka.enabled", havingValue = "true", matchIfMissing = true)
public class ChatMessageConsumer {

    private final EmailNotificationService emailNotificationService;

    @KafkaListener(
            topics = "${kafka.topics.chat-messages:chat-messages}",
            groupId = "${spring.kafka.consumer.group-id:notification-service-group}",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void consumeChatMessageEvent(@Payload(required = false) ChatMessageEvent event) {
        if (event == null) {
            log.debug("[NOTIFICATION-SERVICE Kafka] Skipping null/tombstone chat message event.");
            return;
        }

        log.info("[NOTIFICATION-SERVICE Kafka] Received chat message event: messageId={}, sender={}, recipient={}",
                event.getMessageId(), event.getSenderEmail(), event.getRecipientEmail());

        emailNotificationService.processKafkaNotification(event);
    }
}
