package com.payflow.notification.webhook;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * One row per delivery attempt chain to a single subscription for a single event — an ops-facing
 * audit trail ("did the merchant actually receive event X, and if not, why").
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery {

    @Id
    private UUID id;

    @Column(name = "subscription_id", nullable = false)
    private UUID subscriptionId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private WebhookDeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    protected WebhookDelivery() {
        // JPA
    }

    public WebhookDelivery(UUID subscriptionId, String eventType, String payload) {
        this.id = UUID.randomUUID();
        this.subscriptionId = subscriptionId;
        this.eventType = eventType;
        this.payload = payload;
        this.status = WebhookDeliveryStatus.FAILED;
        this.attemptCount = 0;
        this.createdAt = Instant.now();
    }

    public void recordAttempt(boolean succeeded) {
        this.attemptCount++;
        if (succeeded) {
            this.status = WebhookDeliveryStatus.SUCCEEDED;
            this.deliveredAt = Instant.now();
        } else {
            this.status = WebhookDeliveryStatus.FAILED;
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getSubscriptionId() {
        return subscriptionId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayload() {
        return payload;
    }

    public WebhookDeliveryStatus getStatus() {
        return status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }
}
