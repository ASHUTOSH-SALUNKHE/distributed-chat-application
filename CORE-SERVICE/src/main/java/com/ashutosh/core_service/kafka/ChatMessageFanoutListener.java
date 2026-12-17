package com.ashutosh.core_service.kafka;

import com.ashutosh.core_service.dto.ChatMessageDto;
import com.ashutosh.core_service.websocket.ChatMessageBroadcaster;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Cross-instance WebSocket delivery.
 *
 * Every CORE-SERVICE instance joins with its OWN consumer group (the random UUID
 * suffix), so each instance receives every chat event. Each instance then pushes
 * the message only to the WebSocket clients attached to it.
 */
@Component
@ConditionalOnProperty(name = "kafka.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
public class ChatMessageFanoutListener {

    private final ChatMessageBroadcaster broadcaster;

    @KafkaListener(
            topics = "${kafka.topics.chat-messages:chat-messages}",
            groupId = "#{'core-service-ws-fanout-' + T(java.util.UUID).randomUUID().toString()}"
    )
    public void onChatMessage(ChatMessageEvent event) {
        log.debug("[CORE-SERVICE Kafka fan-out] Broadcasting message {} to local WebSocket clients",
                event.getMessageId());

        ChatMessageDto dto = ChatMessageDto.fromKafkaEvent(event);
        broadcaster.broadcast(dto, event.getConversationId(), event.getRecipientId());
    }
}
