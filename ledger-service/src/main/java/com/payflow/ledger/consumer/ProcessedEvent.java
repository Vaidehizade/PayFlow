package com.payflow.ledger.consumer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Kafka delivery here is at-least-once (the outbox publisher can redeliver, consumer rebalances
 * can redeliver). This table is what turns "at-least-once" into "effectively exactly-once" from
 * the ledger's point of view: every event id is checked against it, and inserted into it, in the
 * SAME transaction as the ledger entries it causes — so a redelivered event is a guaranteed no-op.
 */
@Entity
@Table(name = "processed_events")
public class ProcessedEvent {

    @Id
    private String eventId;

    @Column(nullable = false)
    private Instant processedAt;

    protected ProcessedEvent() {
        // JPA
    }

    public ProcessedEvent(String eventId) {
        this.eventId = eventId;
        this.processedAt = Instant.now();
    }

    public String getEventId() {
        return eventId;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
