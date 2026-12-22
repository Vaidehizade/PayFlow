package com.payflow.ledger.config;

import com.payflow.common.event.PayflowTopics;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Overrides Spring Boot's default listener container factory to add retry-with-backoff and a
 * dead-letter topic: a message that keeps failing (a transient DB blip, a bug) is retried with
 * exponential backoff for up to 30s, then published to "<topic>.dlt" instead of blocking the
 * partition forever or being silently dropped. Someone (or an alert) has to look at the DLT —
 * that's the intended trade-off: we refuse to lose the event, but we also refuse to let one
 * poison message stall every other payment behind it on the same partition indefinitely.
 */
@Configuration
public class KafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaOperations<Object, Object> kafkaOperations) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaOperations,
                (record, exception) -> {
                    String dlt = PayflowTopics.PAYMENT_EVENTS.equals(record.topic())
                            ? PayflowTopics.PAYMENT_EVENTS_DLT
                            : PayflowTopics.REFUND_EVENTS_DLT;
                    return new org.apache.kafka.common.TopicPartition(dlt, record.partition());
                });

        ExponentialBackOff backOff = new ExponentialBackOff(500L, 2.0);
        backOff.setMaxInterval(10_000L);
        backOff.setMaxElapsedTime(30_000L);

        return new DefaultErrorHandler(recoverer, backOff);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<Object, Object> kafkaListenerContainerFactory(
            ConsumerFactory<Object, Object> consumerFactory, DefaultErrorHandler kafkaErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(kafkaErrorHandler);
        return factory;
    }
}
