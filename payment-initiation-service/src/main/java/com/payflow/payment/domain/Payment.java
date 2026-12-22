package com.payflow.payment.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String customerId;

    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    /** Set once we have a gateway-side id (Stripe test-mode PaymentIntent id, or a simulated equivalent). */
    private String gatewayPaymentId;

    /** Populated only when status == FAILED. Drives both the ledger write-off and the RAG lookup. */
    private String failureCode;
    private String failureMessage;

    @Column(nullable = false)
    private boolean testMode;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Payment() {
        // JPA
    }

    public Payment(UUID id, String customerId, long amountMinor, String currency, boolean testMode) {
        this.id = id;
        this.customerId = customerId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = PaymentStatus.PENDING;
        this.testMode = testMode;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public void markSucceeded(String gatewayPaymentId) {
        this.status = PaymentStatus.SUCCEEDED;
        this.gatewayPaymentId = gatewayPaymentId;
        this.updatedAt = Instant.now();
    }

    public void markFailed(String failureCode, String failureMessage) {
        this.status = PaymentStatus.FAILED;
        this.failureCode = failureCode;
        this.failureMessage = failureMessage;
        this.updatedAt = Instant.now();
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

    public PaymentStatus getStatus() {
        return status;
    }

    public String getGatewayPaymentId() {
        return gatewayPaymentId;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public boolean isTestMode() {
        return testMode;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
