package com.payflow.refund.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refunds")
public class Refund {

    @Id
    private UUID id;

    @Column(nullable = false)
    private String paymentId;

    @Column(nullable = false)
    private String customerId;

    @Column(nullable = false)
    private String gatewayPaymentId;

    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RefundStatus status;

    private String gatewayRefundId;
    private String failureCode;
    private String failureMessage;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected Refund() {
        // JPA
    }

    public Refund(UUID id, String paymentId, String customerId, String gatewayPaymentId, long amountMinor, String currency) {
        this.id = id;
        this.paymentId = paymentId;
        this.customerId = customerId;
        this.gatewayPaymentId = gatewayPaymentId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public void markSucceeded(String gatewayRefundId) {
        this.status = RefundStatus.SUCCEEDED;
        this.gatewayRefundId = gatewayRefundId;
        this.updatedAt = Instant.now();
    }

    public void markFailed(String failureCode, String failureMessage) {
        this.status = RefundStatus.FAILED;
        this.failureCode = failureCode;
        this.failureMessage = failureMessage;
        this.updatedAt = Instant.now();
    }

    public void markCompensated(String reason) {
        this.status = RefundStatus.FAILED_COMPENSATED;
        this.failureCode = "ledger_rejected";
        this.failureMessage = reason;
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getPaymentId() {
        return paymentId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getGatewayPaymentId() {
        return gatewayPaymentId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public String getGatewayRefundId() {
        return gatewayRefundId;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
