CREATE TABLE fraud_checks (
    id           UUID PRIMARY KEY,
    customer_id  VARCHAR(100) NOT NULL,
    amount_minor BIGINT       NOT NULL,
    currency     VARCHAR(10)  NOT NULL,
    decision     VARCHAR(10)  NOT NULL,
    reason       VARCHAR(50)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_fraud_checks_customer_id ON fraud_checks (customer_id, created_at DESC);
