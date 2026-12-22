package com.payflow.payment.idempotency;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * One row per Idempotency-Key ever seen by this service.
 *
 * Lifecycle: IN_PROGRESS (reserved, see IdempotencyService) -> COMPLETED (response cached) — or
 * the reservation is stolen back if the owning request crashed before completing (see
 * {@code leaseExpiresAt}). This is what lets us answer "what happens if the exact same request
 * is sent twice" with "the second call never reaches the payment gateway" instead of "we dedupe
 * after the fact."
 */
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyRecord {

    @Id
    private String idempotencyKey;

    @Column(nullable = false)
    private String requestFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IdempotencyStatus status;

    private Integer responseStatus;

    @Column(columnDefinition = "TEXT")
    private String responseBody;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant leaseExpiresAt;

    protected IdempotencyRecord() {
        // JPA
    }

    public IdempotencyRecord(String idempotencyKey, String requestFingerprint, Instant leaseExpiresAt) {
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.status = IdempotencyStatus.IN_PROGRESS;
        this.createdAt = Instant.now();
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public void reserve(String requestFingerprint, Instant leaseExpiresAt) {
        this.requestFingerprint = requestFingerprint;
        this.status = IdempotencyStatus.IN_PROGRESS;
        this.createdAt = Instant.now();
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public void complete(int responseStatus, String responseBody) {
        this.status = IdempotencyStatus.COMPLETED;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public IdempotencyStatus getStatus() {
        return status;
    }

    public Integer getResponseStatus() {
        return responseStatus;
    }

    public String getResponseBody() {
        return responseBody;
    }

    public Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }
}
