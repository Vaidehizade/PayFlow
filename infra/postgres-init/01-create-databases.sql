-- One Postgres instance, one database per service (logical separation, no cross-service FKs) —
-- a deliberate simplification for local dev. In production each of these would be its own
-- Postgres instance so a noisy-neighbor query in one service can't starve another's connections.
CREATE DATABASE payflow_payment;
CREATE DATABASE payflow_ledger;
CREATE DATABASE payflow_refund;
CREATE DATABASE payflow_notification;
CREATE DATABASE payflow_rag;
CREATE DATABASE payflow_fraud;
CREATE DATABASE payflow_mcp;

GRANT ALL PRIVILEGES ON DATABASE payflow_payment TO payflow;
GRANT ALL PRIVILEGES ON DATABASE payflow_ledger TO payflow;
GRANT ALL PRIVILEGES ON DATABASE payflow_refund TO payflow;
GRANT ALL PRIVILEGES ON DATABASE payflow_notification TO payflow;
GRANT ALL PRIVILEGES ON DATABASE payflow_rag TO payflow;
GRANT ALL PRIVILEGES ON DATABASE payflow_fraud TO payflow;
GRANT ALL PRIVILEGES ON DATABASE payflow_mcp TO payflow;

-- pgvector's extension files ship in the pgvector/pgvector:pg16 image; activate it in the one
-- database that needs it (Spring AI's PgVectorStoreAutoConfiguration would also issue this on
-- startup via initialize-schema=true, but doing it here too means the extension is ready even if
-- that auto-init step is ever disabled).
\c payflow_rag
CREATE EXTENSION IF NOT EXISTS vector;

