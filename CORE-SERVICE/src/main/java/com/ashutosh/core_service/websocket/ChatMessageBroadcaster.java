package com.ashutosh.core_service.websocket;

import com.ashutosh.core_service.dto.ChatMessageDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Single place that pushes a chat message to the WebSocket clients connected to
 * THIS service instance. Used both by the Kafka fan-out listener (normal path)
 * and as a local fallback when Kafka is disabled.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChatMessageBroadcaster {

    private final SimpMessagingTemplate messagingTemplate;

    public void broadcast(ChatMessageDto dto, UUID conversationId, String recipientId) {
        try {
            // Everyone currently viewing this conversation
            messagingTemplate.convertAndSend("/topic/conversations/" + conversationId, dto);
            // The recipient's personal queue (matched against the STOMP Principal name = userId)
            messagingTemplate.convertAndSendToUser(recipientId, "/queue/messages", dto);
        } catch (Exception ex) {
            // Best effort: a disconnected client must never break message sending
            log.warn("[CORE-SERVICE WS] Could not deliver message {} via WebSocket: {}", dto.getId(), ex.getMessage());
        }
    }


    /** Pushes a read receipt to everyone watching the conversation. */
    public void broadcastReadReceipt(ChatMessageDto dto, UUID conversationId) {
        try {
            messagingTemplate.convertAndSend("/topic/conversations/" + conversationId + "/receipts", dto);
        } catch (Exception ex) {
            log.warn("[CORE-SERVICE WS] Could not deliver read receipt for message {}: {}",
                    dto.getId(), ex.getMessage());
        }
    }
}
