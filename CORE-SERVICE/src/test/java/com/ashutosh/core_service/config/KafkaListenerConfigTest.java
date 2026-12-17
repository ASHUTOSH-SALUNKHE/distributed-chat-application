package com.ashutosh.core_service.config;

import com.ashutosh.core_service.kafka.ChatMessageEvent;
import com.ashutosh.core_service.kafka.MessageReadEvent;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.producer.Producer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class KafkaListenerConfigTest {

    @Test
    @DisplayName("Consumer factories instantiate Kafka consumers cleanly without JacksonJsonDeserializer config conflicts")
    void consumerFactoriesCreateConsumersCleanly() {
        KafkaListenerConfig config = new KafkaListenerConfig();
        ReflectionTestUtils.setField(config, "bootstrapServers", "localhost:9092");

        try (Consumer<String, ChatMessageEvent> chatConsumer =
                     config.kafkaConsumerFactory().createConsumer("test-chat-group", "test-1");
             Consumer<String, MessageReadEvent> receiptConsumer =
                     config.readReceiptConsumerFactory().createConsumer("test-receipt-group", "test-2")) {
            assertNotNull(chatConsumer);
            assertNotNull(receiptConsumer);
        }
    }

    @Test
    @DisplayName("DLT producer factory and error handler instantiate cleanly with DelegatingByTypeSerializer")
    void dltProducerFactoryAndErrorHandlerCreateCleanly() {
        KafkaListenerConfig config = new KafkaListenerConfig();
        ReflectionTestUtils.setField(config, "bootstrapServers", "localhost:9092");

        ProducerFactory<Object, Object> dltFactory = config.dltProducerFactory();
        try (Producer<Object, Object> producer = dltFactory.createProducer()) {
            assertNotNull(producer);
        }
        KafkaTemplate<Object, Object> dltTemplate = config.dltKafkaTemplate(dltFactory);
        DefaultErrorHandler errorHandler = config.kafkaErrorHandler(dltTemplate);
        assertNotNull(dltTemplate);
        assertNotNull(errorHandler);
    }
}
