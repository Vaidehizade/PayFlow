package com.payflow.ledger.domain;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * One side of a double-entry movement. Every {@link LedgerTransaction} has at least two of these
 * and they always net to zero (sum of CREDIT amounts == sum of DEBIT amounts) — that invariant is
 * what makes "money can't be created or destroyed by a bug in one account's code" provable rather
 * than just asserted.
 */
@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID ledgerTransactionId;

    @Column(nullable = false)
    private String accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private EntryDirection direction;

    @Column(nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false)
    private Instant createdAt;

    protected LedgerEntry() {
        // JPA
    }

    public LedgerEntry(UUID ledgerTransactionId, String accountId, EntryDirection direction,
                        long amountMinor, String currency) {
        this.id = UUID.randomUUID();
        this.ledgerTransactionId = ledgerTransactionId;
        this.accountId = accountId;
        this.direction = direction;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getLedgerTransactionId() {
        return ledgerTransactionId;
    }

    public String getAccountId() {
        return accountId;
    }

    public EntryDirection getDirection() {
        return direction;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
