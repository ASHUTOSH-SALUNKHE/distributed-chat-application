package com.ashutosh.core_service.kafka;

import com.ashutosh.core_service.dto.ChatMessageDto;
import com.ashutosh.core_service.websocket.ChatMessageBroadcaster;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

@Slf4j
@Component
public class ChatMessageProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ChatMessageBroadcaster broadcaster;
    private final Executor fallbackExecutor;

    @Value("${kafka.enabled:true}")
    private boolean kafkaEnabled;

    @Value("${kafka.topics.chat-messages:chat-messages}")
    private String chatMessagesTopic;

    @Value("${kafka.topics.read-receipts:chat-read-receipts}")
    private String readReceiptsTopic;

    @Autowired
    public ChatMessageProducer(KafkaTemplate<String, Object> kafkaTemplate,
                               ChatMessageBroadcaster broadcaster) {
        this(kafkaTemplate, broadcaster, Executors.newVirtualThreadPerTaskExecutor());
    }

    ChatMessageProducer(KafkaTemplate<String, Object> kafkaTemplate,
                        ChatMessageBroadcaster broadcaster,
                        Executor fallbackExecutor) {
        this.kafkaTemplate = kafkaTemplate;
        this.broadcaster = broadcaster;
        this.fallbackExecutor = fallbackExecutor;
    }

    /**
     * Publishes a ChatMessageEvent to Kafka topic asynchronously.
     * Uses conversationId as the partition key to guarantee in-order delivery.
     */
    public void publishMessageEvent(ChatMessageEvent event) {
        if (!kafkaEnabled) {
            log.info("[CORE-SERVICE Kafka] Kafka is disabled. Skipping event publication for messageId: {}",
                    event.getMessageId());
            return;
        }

        String key = event.getConversationId() != null ? event.getConversationId().toString() : event.getSenderId();
        log.info("[CORE-SERVICE Kafka] Publishing message event to topic '{}' with key '{}', sender: {}, recipient: {}",
                chatMessagesTopic, key, event.getSenderEmail(), event.getRecipientEmail());

        try {
            CompletableFuture<SendResult<String, Object>> future = kafkaTemplate.send(chatMessagesTopic, key, event);
            future.whenCompleteAsync((result, ex) -> {
                if (ex == null) {
                    log.info("[CORE-SERVICE Kafka] Successfully published messageId '{}' to partition {} with offset {}",
                            event.getMessageId(),
                            result.getRecordMetadata().partition(),
                            result.getRecordMetadata().offset());
                } else {
                    log.error("[CORE-SERVICE Kafka] Failed to publish messageId '{}' to Kafka topic '{}': {}",
                            event.getMessageId(), chatMessagesTopic, ex.getMessage(), ex);
                    // Last-resort fallback offloaded off the Kafka producer network thread
                    broadcaster.broadcast(ChatMessageDto.fromKafkaEvent(event),
                            event.getConversationId(), event.getRecipientId());
                }
            }, fallbackExecutor);
        } catch (Exception ex) {
            log.error("[CORE-SERVICE Kafka] Exception while queuing Kafka message for messageId '{}': {}",
                    event.getMessageId(), ex.getMessage(), ex);
            fallbackExecutor.execute(() -> broadcaster.broadcast(ChatMessageDto.fromKafkaEvent(event),
                    event.getConversationId(), event.getRecipientId()));
        }
    }

    /** Publishes a read receipt so every instance can push it to its local clients. */
    public void publishReadReceipt(MessageReadEvent event) {
        if (!kafkaEnabled) {
            log.info("[CORE-SERVICE Kafka] Kafka is disabled. Skipping read receipt for messageId: {}",
                    event.getMessageId());
            return;
        }

        String key = event.getConversationId() != null
                ? event.getConversationId().toString()
                : event.getMessageId().toString();
        try {
            CompletableFuture<SendResult<String, Object>> future =
                    kafkaTemplate.send(readReceiptsTopic, key, event);
            future.whenCompleteAsync((result, ex) -> {
                if (ex == null) {
                    log.info("[CORE-SERVICE Kafka] Published read receipt for messageId '{}'", event.getMessageId());
                } else {
                    log.error("[CORE-SERVICE Kafka] Failed to publish read receipt for messageId '{}': {}",
                            event.getMessageId(), ex.getMessage(), ex);
                    broadcaster.broadcastReadReceipt(ChatMessageDto.fromReadEvent(event), event.getConversationId());
                }
            }, fallbackExecutor);
        } catch (Exception ex) {
            log.error("[CORE-SERVICE Kafka] Exception while queuing read receipt for messageId '{}': {}",
                    event.getMessageId(), ex.getMessage(), ex);
            fallbackExecutor.execute(() -> broadcaster.broadcastReadReceipt(
                    ChatMessageDto.fromReadEvent(event), event.getConversationId()));
        }
    }
}
