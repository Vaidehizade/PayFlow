CREATE TABLE refunds (
    id                 UUID PRIMARY KEY,
    payment_id         VARCHAR(255) NOT NULL,
    customer_id        VARCHAR(255) NOT NULL,
    gateway_payment_id VARCHAR(255) NOT NULL,
    amount_minor       BIGINT       NOT NULL,
    currency           VARCHAR(3)   NOT NULL,
    status             VARCHAR(25)  NOT NULL,
    gateway_refund_id  VARCHAR(255),
    failure_code       VARCHAR(100),
    failure_message    TEXT,
    created_at         TIMESTAMPTZ  NOT NULL,
    updated_at         TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_refunds_payment_id ON refunds (payment_id);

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

CREATE TABLE processed_events (
    event_id     VARCHAR(255) PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);
