package com.payflow.ledger.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** Groups exactly the entries that make up one balanced movement (always >= 2 entries, debits == credits). */
@Entity
@Table(name = "ledger_transactions")
public class LedgerTransaction {

    @Id
    private UUID id;

    /** The paymentId or refundId this movement is for. */
    @Column(nullable = false)
    private String referenceId;

    @Column(nullable = false, length = 20)
    private String referenceType; // PAYMENT | REFUND

    @Column(nullable = false)
    private Instant createdAt;

    protected LedgerTransaction() {
        // JPA
    }

    public LedgerTransaction(String referenceId, String referenceType) {
        this.id = UUID.randomUUID();
        this.referenceId = referenceId;
        this.referenceType = referenceType;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public String getReferenceType() {
        return referenceType;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
