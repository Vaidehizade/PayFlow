package com.payflow.fraud.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One audit row per scoring call — "what did the fraud service decide, and why" for every payment. */
@Entity
@Table(name = "fraud_checks")
public class FraudCheck {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 10)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private FraudDecision decision;

    @Column(nullable = false, length = 50)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected FraudCheck() {
        // JPA
    }

    public FraudCheck(String customerId, long amountMinor, String currency,
                       FraudDecision decision, String reason) {
        this.id = UUID.randomUUID();
        this.customerId = customerId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.decision = decision;
        this.reason = reason;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public FraudDecision getDecision() {
        return decision;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
