-- Everything pgvector/chat-memory need is auto-initialized by Spring AI itself (see
-- application.yml); this is the one migration for tables this service owns directly.

CREATE TABLE assistant_feedback (
    id          UUID PRIMARY KEY,
    question_id UUID NOT NULL,
    question    TEXT NOT NULL,
    helpful     BOOLEAN NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_assistant_feedback_question_id ON assistant_feedback (question_id);

-- A row here means: a real transaction's live failure code had no matching runbook — neither
-- semantically nor via the exact-match safety net. Evidence of the system's own knowledge gaps,
-- queryable instead of buried in a log line.
CREATE TABLE unmatched_failure_codes (
    failure_code  VARCHAR(100) PRIMARY KEY,
    occurrences   INT         NOT NULL DEFAULT 1,
    first_seen_at TIMESTAMPTZ NOT NULL,
    last_seen_at  TIMESTAMPTZ NOT NULL
);
