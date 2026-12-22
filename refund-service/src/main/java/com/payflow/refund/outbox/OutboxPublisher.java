package com.payflow.refund.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.common.event.EventEnvelope;
import com.payflow.common.event.PayflowTopics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.TimeUnit;

/** Same outbox-polling pattern as payment-initiation-service, publishing to refund.events instead. */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public OutboxPublisher(OutboxEventRepository repository, KafkaTemplate<String, String> kafkaTemplate,
                            ObjectMapper objectMapper) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelay = 500)
    @Transactional
    public void publishPending() {
        List<OutboxEvent> pending = repository.findTop100ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        for (OutboxEvent event : pending) {
            try {
                EventEnvelope envelope = EventEnvelope.create(
                        event.getEventType(), event.getAggregateId(), event.getCorrelationId(), event.getPayload());
                String envelopeJson = objectMapper.writeValueAsString(envelope);

                kafkaTemplate.send(PayflowTopics.REFUND_EVENTS, event.getAggregateId(), envelopeJson)
                        .get(5, TimeUnit.SECONDS);

                event.markPublished();
                log.info("Published {} for refund {} (eventId={})", event.getEventType(), event.getAggregateId(), envelope.eventId());
            } catch (Exception e) {
                log.warn("Failed to publish outbox event {} — will retry next poll", event.getId(), e);
            }
        }
    }
}
