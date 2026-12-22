package com.payflow.payment.outbox;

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

/**
 * Polls the outbox table and publishes PENDING rows to Kafka, marking each PUBLISHED once the
 * broker has acked it. Runs every 500ms — for a portfolio-scale workload a poller is far simpler
 * to run and explain than wiring up Debezium/CDC, at the cost of a small publish latency and a
 * steady trickle of near-empty SELECTs. (The honest trade-off to name in an interview: CDC
 * removes that polling cost and latency, but adds an extra moving part watching the DB's WAL.)
 *
 * Delivery is at-least-once: if the process dies after the Kafka ack but before the status update
 * commits, the same event is republished on restart. Every consumer (ledger-service,
 * notification-service) is therefore required to dedupe by {@code eventId} — see their
 * processed_events table.
 */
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

                kafkaTemplate.send(PayflowTopics.PAYMENT_EVENTS, event.getAggregateId(), envelopeJson)
                        .get(5, TimeUnit.SECONDS);

                event.markPublished();
                log.info("Published {} for payment {} (eventId={})", event.getEventType(), event.getAggregateId(), envelope.eventId());
            } catch (Exception e) {
                log.warn("Failed to publish outbox event {} — will retry next poll", event.getId(), e);
                // Leave PENDING; next poll retries. Kafka's own idempotent producer settings
                // (see application.yml) prevent a retried send from being duplicated on the broker side.
            }
        }
    }
}
