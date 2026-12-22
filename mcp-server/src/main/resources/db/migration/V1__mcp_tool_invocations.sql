CREATE TABLE mcp_tool_invocations (
    id              UUID PRIMARY KEY,
    tool_name       VARCHAR(100) NOT NULL,
    args_summary    TEXT         NOT NULL,
    succeeded       BOOLEAN      NOT NULL,
    outcome_summary TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL
);

CREATE INDEX idx_mcp_tool_invocations_created_at ON mcp_tool_invocations (created_at DESC);
