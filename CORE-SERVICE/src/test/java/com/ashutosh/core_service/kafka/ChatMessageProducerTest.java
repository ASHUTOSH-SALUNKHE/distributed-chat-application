package com.ashutosh.core_service.kafka;

import com.ashutosh.core_service.dto.ChatMessageDto;
import com.ashutosh.core_service.websocket.ChatMessageBroadcaster;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatMessageProducerTest {

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private ChatMessageBroadcaster broadcaster;

    @Test
    @DisplayName("Failed Kafka send future runs fallback broadcaster on injected async executor")
    void asyncFallbackRunsOnExecutorOnFailure() {
        AtomicBoolean executedOnFallbackExecutor = new AtomicBoolean(false);
        Executor trackingExecutor = runnable -> {
            executedOnFallbackExecutor.set(true);
            runnable.run();
        };

        ChatMessageProducer producer = new ChatMessageProducer(kafkaTemplate, broadcaster, trackingExecutor);
        ReflectionTestUtils.setField(producer, "kafkaEnabled", true);
        ReflectionTestUtils.setField(producer, "chatMessagesTopic", "chat-messages");
        ReflectionTestUtils.setField(producer, "readReceiptsTopic", "chat-read-receipts");

        CompletableFuture<SendResult<String, Object>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Broker unavailable"));
        UUID convId = UUID.randomUUID();

        ChatMessageEvent event = ChatMessageEvent.builder()
                .messageId(UUID.randomUUID())
                .conversationId(convId)
                .senderId("u1")
                .senderEmail("u1@chat.com")
                .recipientId("u2")
                .recipientEmail("u2@chat.com")
                .content("Hello")
                .sentAt(Instant.now())
                .build();

        when(kafkaTemplate.send("chat-messages", convId.toString(), event)).thenReturn(failedFuture);

        producer.publishMessageEvent(event);

        assertTrue(executedOnFallbackExecutor.get());
        verify(broadcaster).broadcast(any(ChatMessageDto.class), eq(convId), eq("u2"));
    }

    @Test
    @DisplayName("Failed read receipt send future runs fallback broadcastReadReceipt on executor")
    void asyncReadReceiptFallbackRunsOnExecutorOnFailure() {
        AtomicBoolean executedOnFallbackExecutor = new AtomicBoolean(false);
        Executor trackingExecutor = runnable -> {
            executedOnFallbackExecutor.set(true);
            runnable.run();
        };

        ChatMessageProducer producer = new ChatMessageProducer(kafkaTemplate, broadcaster, trackingExecutor);
        ReflectionTestUtils.setField(producer, "kafkaEnabled", true);
        ReflectionTestUtils.setField(producer, "chatMessagesTopic", "chat-messages");
        ReflectionTestUtils.setField(producer, "readReceiptsTopic", "chat-read-receipts");

        CompletableFuture<SendResult<String, Object>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Broker down"));
        UUID convId = UUID.randomUUID();
        MessageReadEvent event = MessageReadEvent.builder()
                .messageId(UUID.randomUUID())
                .conversationId(convId)
                .senderId("u1")
                .recipientId("u2")
                .readAt(Instant.now())
                .build();

        when(kafkaTemplate.send("chat-read-receipts", convId.toString(), event)).thenReturn(failedFuture);

        producer.publishReadReceipt(event);

        assertTrue(executedOnFallbackExecutor.get());
        verify(broadcaster).broadcastReadReceipt(any(ChatMessageDto.class), eq(convId));
    }
}
