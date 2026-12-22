CREATE TABLE notifications (
    id           UUID PRIMARY KEY,
    event_id     VARCHAR(255) NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    recipient_id VARCHAR(255) NOT NULL,
    channel      VARCHAR(20)  NOT NULL,
    message      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_notifications_recipient_id ON notifications (recipient_id, created_at DESC);

CREATE TABLE processed_events (
    event_id     VARCHAR(255) PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);
