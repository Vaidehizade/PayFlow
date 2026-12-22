CREATE TABLE payments (
    id               UUID PRIMARY KEY,
    customer_id      VARCHAR(255) NOT NULL,
    amount_minor     BIGINT       NOT NULL,
    currency         VARCHAR(3)   NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    gateway_payment_id VARCHAR(255),
    failure_code     VARCHAR(100),
    failure_message  TEXT,
    test_mode        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ  NOT NULL,
    updated_at       TIMESTAMPTZ  NOT NULL,
    version          BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX idx_payments_status_created_at ON payments (status, created_at DESC);

CREATE TABLE outbox_events (
    id              UUID PRIMARY KEY,
    aggregate_id    VARCHAR(255) NOT NULL,
    event_type      VARCHAR(100) NOT NULL,
    payload         TEXT         NOT NULL,
    correlation_id  VARCHAR(255),
    status          VARCHAR(20)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    published_at    TIMESTAMPTZ
);

CREATE INDEX idx_outbox_status_created_at ON outbox_events (status, created_at ASC);

CREATE TABLE idempotency_keys (
    idempotency_key     VARCHAR(255) PRIMARY KEY,
    request_fingerprint VARCHAR(64)  NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    response_status     INT,
    response_body       TEXT,
    created_at          TIMESTAMPTZ  NOT NULL,
    lease_expires_at    TIMESTAMPTZ  NOT NULL
);
