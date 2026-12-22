CREATE TABLE ledger_transactions (
    id             UUID PRIMARY KEY,
    reference_id   VARCHAR(255) NOT NULL,
    reference_type VARCHAR(20)  NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_ledger_transactions_reference_id ON ledger_transactions (reference_id);

CREATE TABLE ledger_entries (
    id                     UUID PRIMARY KEY,
    ledger_transaction_id  UUID         NOT NULL REFERENCES ledger_transactions (id),
    account_id             VARCHAR(255) NOT NULL,
    direction              VARCHAR(10)  NOT NULL,
    amount_minor           BIGINT       NOT NULL,
    currency               VARCHAR(3)   NOT NULL,
    created_at             TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_ledger_entries_account_id ON ledger_entries (account_id);
CREATE INDEX idx_ledger_entries_transaction_id ON ledger_entries (ledger_transaction_id);

CREATE TABLE processed_events (
    event_id     VARCHAR(255) PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);
