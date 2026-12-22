# PayFlow — AI-Assisted Payments Platform

An event-driven payments platform (initiation, fraud check, ledger, refunds, notifications)
built with the correctness patterns real payment systems need — idempotency, a transactional
outbox, a choreographed saga with real compensation — plus an AI assistant that answers "why did
this payment fail?" and an MCP server that lets any AI agent investigate failures through a
narrow, independently-guarded set of tools. A JWT-gated gateway, a live SSE activity feed, and
signed webhooks round out the parts a real payments platform can't skip. Sandbox-only: Stripe
test mode (or a fully-offline simulated gateway), fake data only, never real card data — see
"What this is (and isn't)" below before taking "production-grade patterns" to mean
"production-ready."

> New here? Start with [`docs/01-problem-statement.md`](docs/01-problem-statement.md), then
> [`docs/04-differentiators.md`](docs/04-differentiators.md) if you want the pitch before the
> detail.

## Why this exists

Most "payments" portfolio projects are a REST endpoint and a database row. This one is built to
show the things that actually separate a payments system from a CRUD app: safe retries under
concurrency, atomic event publishing, a real compensating action when a saga step can't be
reconciled, and an AI layer with the same discipline about refusing to guess that the payments
layer has about refusing to double-charge. See
[`docs/04-differentiators.md`](docs/04-differentiators.md) for the full case.

## Architecture

```mermaid
flowchart LR
    Customer((Customer / client app))
    Agent((AI agent<br/>e.g. Claude Desktop))

    Gateway[API Gateway]
    MCP[MCP Server]

    Customer -->|HTTPS| Gateway
    Agent -->|MCP / SSE| MCP

    Gateway --> Platform[PayFlow platform]
    MCP --> Platform

    Platform -->|test-mode only| Stripe[(Stripe sandbox)]
```

Full container diagram, sequence diagrams (happy path, refund saga + compensation, RAG
investigation, MCP tool call) in [`docs/02-architecture.md`](docs/02-architecture.md).

## What's in here

| Service | Port | What it owns |
|---|---|---|
| `api-gateway` | 8080 | Single entry point, JWT auth, correlation-id minting, Redis-backed rate limiting |
| `payment-initiation-service` | 8081 | Create payments, idempotency, transactional outbox, fraud pre-check, Stripe (or simulated) gateway |
| `ledger-service` | 8082 | Double-entry ledger, consumes `payment.events`/`refund.events` |
| `refund-service` | 8083 | Refund saga, compensation on ledger rejection |
| `notification-service` | 8084 | Simulated customer notifications, live SSE feed, signed webhook delivery |
| `rag-assistant-service` | 8085 | "Why did this fail?" — streaming, multi-turn, tool-augmented RAG over failure runbooks (Spring AI + pgvector + local Ollama) |
| `mcp-server` | 8086 | MCP tools for AI agents to investigate/act, with independent safety guardrails and a full audit trail |
| `fraud-service` | 8087 | Synchronous pre-charge fraud check (amount threshold + Redis velocity counter), fails open |
| `frontend` | 5173 | React dashboard (login, payments, live activity feed, streaming assistant chat) |

## Quickstart

```bash
cd infra
docker compose up --build
```

Runs fully offline (simulated Stripe gateway, local embedding model, local Ollama LLM) — no API
keys required to see the whole system work, AI included. Open http://localhost:5173 for the
dashboard (demo login: `demo` / `demo123`), or see
[`docs/07-local-setup-and-demo.md`](docs/07-local-setup-and-demo.md) for a full curl-based demo
script and how to connect Claude Desktop to the MCP server.

To use the real Stripe test-mode API instead of the simulated gateway:
```bash
export STRIPE_MODE=live STRIPE_SECRET_KEY=sk_test_...
```

## Tech stack

Java 21 / Spring Boot 3.3 (Maven multi-module reactor) · Spring Cloud Gateway (JWT auth filter,
reactive) · Spring Kafka · Resilience4j · Spring AI 1.0 (local Ollama + local ONNX embeddings +
pgvector, streaming + chat memory) · Spring AI MCP · Postgres (pgvector) · Kafka (KRaft) · Redis
· Server-Sent Events · HMAC-SHA256 webhooks · React/Vite · Docker · Kubernetes (kustomize) ·
GitHub Actions · OpenTelemetry → Tempo + Prometheus → Grafana.

## What this is (and isn't)

This demonstrates production-grade **patterns** — idempotency, outbox, saga compensation, circuit
breakers with an explicit fail-open/fail-closed choice per dependency, JWT auth, signed webhooks,
a full AI-agent audit trail. It is **not** a bank-deployable product: that needs PCI-DSS
certification, a banking license or BaaS partner, real fraud/AML (not an amount threshold and a
velocity counter), SOC2, penetration-tested infra, 24/7 ops, and legal/compliance review — none
of which is code. The gap between "demonstrates the right engineering judgment" and "ready to
move real money" is organizational, not technical, and this project is deliberately honest about
which side of that line it's on.

## Documentation

- [`docs/01-problem-statement.md`](docs/01-problem-statement.md) — the problem and what this
  project does about it
- [`docs/02-architecture.md`](docs/02-architecture.md) — container diagram + sequence diagrams
- [`docs/03-system-design-principles.md`](docs/03-system-design-principles.md) — every pattern
  used, the problem it solves, the alternative considered, the trade-off made
- [`docs/04-differentiators.md`](docs/04-differentiators.md) — the "why this isn't just CRUD" case
- [`docs/05-interview-qna.md`](docs/05-interview-qna.md) — 35+ Q&A pairs with model answers, for
  interview prep
- [`docs/06-runbooks/`](docs/06-runbooks/) — the actual RAG corpus (failure runbooks)
- [`docs/07-local-setup-and-demo.md`](docs/07-local-setup-and-demo.md) — how to run it and a demo
  script
- [`docs/08-test-plan.md`](docs/08-test-plan.md) — every test case (46 E2E + unit), runnable via
  [`infra/e2e-tests.sh`](infra/e2e-tests.sh) and `./mvnw test`
- [`docs/09-user-scenarios.md`](docs/09-user-scenarios.md) — the same system from five personas'
  points of view (customer, support agent, AI agent, ops, integrating developer), as a
  Given/When/Then UAT script

## Repository layout

```
common/                      shared envelope types, correlation-id + idempotency plumbing
payment-initiation-service/  create payments, idempotency, outbox, fraud pre-check, Stripe/simulated gateway
ledger-service/               double-entry ledger, Kafka consumer
refund-service/               refund saga + compensation
notification-service/         simulated notifications, live SSE feed, signed webhook delivery
fraud-service/                 synchronous fraud check (amount threshold + Redis velocity)
rag-assistant-service/        RAG assistant (Spring AI + pgvector + Ollama, streaming + memory)
mcp-server/                   MCP tools for AI agents + tool-call audit trail
api-gateway/                  single entry point (Spring Cloud Gateway), JWT auth
frontend/                     React/Vite dashboard (login, live activity, streaming chat)
infra/                        docker-compose, Grafana/Prometheus/Tempo config, Kubernetes manifests
.github/workflows/            CI (build, test, Docker image build)
docs/                         full documentation set (see above)
```

## Running tests

```bash
./mvnw test              # every Java module
cd frontend && npm install && npm run build
```
# PayFlow
