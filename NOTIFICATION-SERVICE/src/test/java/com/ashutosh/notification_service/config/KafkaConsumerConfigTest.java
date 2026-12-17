package com.ashutosh.notification_service.config;

import com.ashutosh.notification_service.dto.ChatMessageEvent;
import jakarta.mail.internet.AddressException;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.PartitionInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class KafkaConsumerConfigTest {

    private KafkaConsumerConfig config;

    @BeforeEach
    void setUp() {
        config = new KafkaConsumerConfig();
        ReflectionTestUtils.setField(config, "bootstrapServers", "localhost:9092");
        ReflectionTestUtils.setField(config, "groupId", "notification-service-group");
        ReflectionTestUtils.setField(config, "autoOffsetReset", "earliest");
    }

    @Test
    @DisplayName("ConsumerFactory uses ErrorHandlingDeserializer + JacksonJsonDeserializer with safe settings")
    void consumerFactoryUsesSafeDeserializationSettings() {
        ConsumerFactory<String, ChatMessageEvent> factory = config.consumerFactory();
        Map<String, Object> props = factory.getConfigurationProperties();

        assertEquals(ErrorHandlingDeserializer.class, props.get(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG));
        assertEquals(ErrorHandlingDeserializer.class, props.get(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG));
        assertEquals(JacksonJsonDeserializer.class, props.get(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS));
        assertEquals("com.ashutosh.notification_service.dto", props.get(JacksonJsonDeserializer.TRUSTED_PACKAGES));
        assertEquals(false, props.get(JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS));
        assertEquals(ChatMessageEvent.class, props.get(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE));
    }

    @Test
    @DisplayName("ContainerFactory enables observation for distributed trace propagation")
    void containerFactoryEnablesObservation() {
        ConsumerFactory<String, ChatMessageEvent> consumerFactory = config.consumerFactory();
        @SuppressWarnings("unchecked")
        KafkaTemplate<Object, Object> template = mock(KafkaTemplate.class);
        CommonErrorHandler errorHandler = config.kafkaErrorHandler(template);

        ConcurrentKafkaListenerContainerFactory<String, ChatMessageEvent> containerFactory =
                config.kafkaListenerContainerFactory(consumerFactory, errorHandler);

        assertTrue(containerFactory.getContainerProperties().isObservationEnabled());
    }

    @Test
    @DisplayName("Non-retryable exceptions route immediately to <topic>.DLT while transient exceptions retry")
    @SuppressWarnings("unchecked")
    void errorHandlerRoutesNonRetryableExceptionsToDltImmediately() {
        KafkaTemplate<Object, Object> template = mock(KafkaTemplate.class);
        SendResult<Object, Object> sendResult = mock(SendResult.class);
        when(template.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(sendResult));

        DefaultErrorHandler errorHandler = (DefaultErrorHandler) config.kafkaErrorHandler(template);
        Consumer<?, ?> consumer = mock(Consumer.class);
        when(consumer.partitionsFor(eq("chat-messages.DLT"), any()))
                .thenReturn(List.of(new PartitionInfo("chat-messages.DLT", 0, null, null, null)));
        MessageListenerContainer container = mock(MessageListenerContainer.class);

        ConsumerRecord<String, String> record = new ConsumerRecord<>("chat-messages", 0, 1L, "key-1", "payload");

        assertTrue(errorHandler.handleOne(
                new ListenerExecutionFailedException("auth", new MailAuthenticationException("bad creds")),
                record, consumer, container));
        assertTrue(errorHandler.handleOne(
                new ListenerExecutionFailedException("illegal", new IllegalArgumentException("bad email")),
                record, consumer, container));
        assertTrue(errorHandler.handleOne(
                new ListenerExecutionFailedException("addr", new AddressException("invalid")),
                record, consumer, container));

        ArgumentCaptor<ProducerRecord<Object, Object>> dltCaptor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(template, times(3)).send(dltCaptor.capture());
        dltCaptor.getAllValues().forEach(pr -> assertEquals("chat-messages.DLT", pr.topic()));

        // Transient MailSendException is retried rather than immediately sent to DLT
        ConsumerRecord<String, String> transientRecord = new ConsumerRecord<>("chat-messages", 0, 2L, "key-2", "payload");
        assertFalse(errorHandler.handleOne(
                new ListenerExecutionFailedException("transient", new MailSendException("timeout")),
                transientRecord, consumer, container));
        verify(template, times(3)).send(any(ProducerRecord.class));
    }
}
