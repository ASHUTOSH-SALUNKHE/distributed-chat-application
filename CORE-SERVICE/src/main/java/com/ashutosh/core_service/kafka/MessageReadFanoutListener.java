package com.ashutosh.core_service.kafka;

import com.ashutosh.core_service.dto.ChatMessageDto;
import com.ashutosh.core_service.websocket.ChatMessageBroadcaster;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Broadcasts read receipts on every CORE-SERVICE instance.
 * Uses its own consumer group suffix so each instance receives every event.
 */
@Component
@ConditionalOnProperty(name = "kafka.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class MessageReadFanoutListener {

    private final ChatMessageBroadcaster broadcaster;

    @KafkaListener(
            topics = "${kafka.topics.read-receipts:chat-read-receipts}",
            groupId = "#{'core-service-ws-receipts-' + T(java.util.UUID).randomUUID().toString()}",
            containerFactory = "readReceiptListenerContainerFactory"
    )
    public void onReadReceipt(MessageReadEvent event) {
        log.debug("[CORE-SERVICE Kafka fan-out] Broadcasting read receipt for message {}", event.getMessageId());
        broadcaster.broadcastReadReceipt(ChatMessageDto.fromReadEvent(event), event.getConversationId());
    }
}
