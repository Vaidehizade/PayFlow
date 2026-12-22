# Architecture

## System context

```mermaid
flowchart LR
    Customer((Customer / client app))
    Agent((AI agent<br/>e.g. Claude Desktop))
    Ops((Support engineer))

    Gateway[API Gateway]
    MCP[MCP Server]

    Customer -->|HTTPS| Gateway
    Ops -->|HTTPS| Gateway
    Agent -->|MCP / SSE| MCP

    Gateway --> Platform[PayFlow platform]
    MCP --> Platform

    Platform -->|test-mode only| Stripe[(Stripe sandbox)]
```

An AI agent never talks to the payments core directly — it only ever goes through the MCP
server, which is a separate trust boundary from the API gateway human/client traffic uses.

**Security boundary:** every route behind the gateway except `POST /api/auth/login` requires a
valid JWT (`Authorization: Bearer <token>`, HS256, minted by the gateway itself for one
hardcoded demo user — see `JwtAuthenticationFilter`, a `GlobalFilter` that short-circuits with
401 before a request ever reaches a backend route). This is a real auth *mechanism* demonstrated
end-to-end, not a real *identity provider* — see `docs/04-differentiators.md` for what would
actually be needed to run this for real users.

## Container diagram

```mermaid
flowchart TB
    subgraph Edge
        GW[api-gateway<br/>Spring Cloud Gateway]
        FE[frontend<br/>React dashboard]
        MCPS[mcp-server<br/>Spring AI MCP]
    end

    subgraph Core services
        PI[payment-initiation-service]
        LG[ledger-service]
        RF[refund-service]
        NT[notification-service]
        FR[fraud-service]
    end

    subgraph AI
        RAG[rag-assistant-service<br/>Spring AI + pgvector + Ollama]
    end

    subgraph Infra
        PG[(Postgres<br/>one DB per service)]
        KF[(Kafka)]
        RD[(Redis)]
        OTel[Tempo / Prometheus / Grafana]
    end

    Merchant((Merchant's webhook<br/>endpoint))

    FE --> GW
    GW --> PI
    GW --> LG
    GW --> RF
    GW --> NT
    GW --> RAG
    GW --> FR
    GW --> MCPS
    GW -. rate limit .-> RD

    MCPS --> PI
    MCPS --> RF
    MCPS --> RAG

    PI -->|payment.events| KF
    RF -->|refund.events| KF
    KF --> LG
    KF --> NT
    LG -. RefundLedgerRejected .-> KF
    KF --> RF

    RF -->|sync lookup| PI
    RAG -->|sync lookup| PI
    PI -->|sync fraud check<br/>circuit breaker, fails OPEN| FR
    FR -. velocity counter .-> RD

    NT -->|SSE, live push| FE
    NT -->|HMAC-signed webhook| Merchant

    PI --> PG
    LG --> PG
    RF --> PG
    NT --> PG
    RAG --> PG
    FR --> PG
    MCPS --> PG

    PI -.-> OTel
    LG -.-> OTel
    RF -.-> OTel
    NT -.-> OTel
    RAG -.-> OTel
    FR -.-> OTel
    GW -.-> OTel
```

Notes on what's deliberate here:

- **One Postgres instance, one database per service.** Logical separation without the
  operational cost of 6 separate Postgres clusters for a portfolio-scale system. No service
  reaches across to another's database or tables — every cross-service read goes through that
  service's REST API.
- **Kafka connects the core services; REST connects a service to a *decision* it needs right
  now.** refund-service calls payment-initiation-service synchronously to validate a refund
  request before accepting it (see the sequence diagram below), and payment-initiation-service
  calls fraud-service synchronously before ever reaching the Stripe gateway — both are
  read-then-decide steps, not facts to propagate, so neither is an event.
- **The gateway and the MCP server are two separate front doors** with different trust levels:
  the gateway serves human/client traffic (now behind a JWT, see above) and rate-limits it; the
  MCP server serves AI-agent traffic and independently re-verifies safety invariants (see
  `refund_sandbox_payment`) rather than trusting the gateway's auth/rate limiting to be the only
  thing standing between an agent and production.
- **fraud-service fails OPEN, deliberately.** If it's unreachable, `ResilientFraudGateway`'s
  circuit breaker fallback lets the payment through rather than blocking every charge in the
  platform on one internal dependency's outage — the opposite choice from the Stripe gateway,
  where a failure means the charge itself didn't happen. Logged loudly (WARN) either way, so the
  trade-off is never silent. See `docs/04-differentiators.md`.
- **notification-service is the one fan-out point for "a payment/refund event happened"**: it
  already consumes every `payment.events`/`refund.events` message to build its own notification
  log, so the same consumed event also drives the live SSE push to the dashboard and the signed
  webhook delivery to any registered merchant URL — one `NotificationPersistedEvent`, two
  `@TransactionalEventListener(phase = AFTER_COMMIT)` subscribers, no new Kafka consumer group.

## Sequence: happy-path payment

```mermaid
sequenceDiagram
    participant C as Client
    participant GW as api-gateway
    participant PI as payment-initiation-service
    participant DB as Postgres (payflow_payment)
    participant KF as Kafka (payment.events)
    participant LG as ledger-service
    participant NT as notification-service

    C->>GW: POST /api/payments (Idempotency-Key)
    GW->>PI: POST /payments (correlation id minted at edge)
    PI->>DB: reserve idempotency key (short txn)
    PI->>PI: call Stripe sandbox (circuit breaker + retry)
    PI->>DB: save Payment + OutboxEvent (one txn)
    PI->>DB: complete idempotency record (short txn)
    PI-->>GW: 201 PaymentResponse
    GW-->>C: 201 PaymentResponse

    loop every 500ms
        PI->>DB: poll PENDING outbox rows
        PI->>KF: publish PaymentSucceeded
        PI->>DB: mark PUBLISHED
    end

    KF->>LG: PaymentSucceeded
    LG->>LG: dedupe by eventId, post debit/credit entries
    KF->>NT: PaymentSucceeded
    NT->>NT: dedupe by eventId, log "notification sent"
```

## Sequence: payment failure → RAG investigation

```mermaid
sequenceDiagram
    participant Ops as Support engineer
    participant GW as api-gateway
    participant RAG as rag-assistant-service
    participant PI as payment-initiation-service
    participant VS as pgvector

    Ops->>GW: POST /api/assistant/ask {question, transactionId}
    GW->>RAG: forward
    RAG->>PI: GET /payments/{id} (circuit breaker)
    PI-->>RAG: status=FAILED, failureCode=card_declined
    RAG->>VS: similaritySearch("card_declined " + question)
    VS-->>RAG: top-k runbook chunks (+ similarity scores)
    alt nothing clears the similarity threshold
        RAG-->>GW: "I don't have enough information" (no LLM call)
    else grounded
        RAG->>RAG: build prompt (live data + runbook text)
        RAG->>Claude: chatClient.prompt()...call()
        Claude-->>RAG: answer
        RAG-->>GW: answer + cited sources + confidence
    end
    GW-->>Ops: AskResponse
```

## Sequence: refund saga, including compensation

```mermaid
sequenceDiagram
    participant C as Client
    participant RF as refund-service
    participant PI as payment-initiation-service
    participant Stripe as Stripe sandbox
    participant KF as Kafka (refund.events)
    participant LG as ledger-service

    C->>RF: POST /refunds (Idempotency-Key)
    RF->>RF: reserve idempotency key
    RF->>PI: GET /payments/{id} (validate refundable amount)
    PI-->>RF: payment snapshot
    RF->>Stripe: refund (circuit breaker + retry)
    Stripe-->>RF: success, gatewayRefundId
    RF->>RF: save Refund(SUCCEEDED) + OutboxEvent (one txn)
    RF->>KF: publish RefundSucceeded

    KF->>LG: RefundSucceeded
    LG->>LG: check merchant receivable balance

    alt balance covers the refund
        LG->>LG: post debit/credit entries
    else balance does NOT cover it (bug/race)
        LG->>KF: publish RefundLedgerRejected
        KF->>RF: RefundLedgerRejected
        RF->>RF: mark Refund FAILED_COMPENSATED
        RF->>KF: publish RefundCompensated
        Note over LG,RF: ledger never posted bad entries —<br/>only this one refund record is flagged,<br/>not the books
    end
```

## Sequence: MCP tool call

```mermaid
sequenceDiagram
    participant Agent as AI agent (Claude Desktop)
    participant MCP as mcp-server
    participant PI as payment-initiation-service
    participant RF as refund-service

    Agent->>MCP: tool call refund_sandbox_payment(txnId, amount, reason)
    MCP->>PI: GET /payments/{id}
    PI-->>MCP: payment snapshot (testMode=true/false)
    alt testMode == false
        MCP-->>Agent: "Refused: not a sandbox/test-mode payment"
    else testMode == true and status == SUCCEEDED
        MCP->>MCP: derive deterministic Idempotency-Key from (txnId, amount, reason)
        MCP->>RF: POST /refunds
        RF-->>MCP: RefundResponse
        MCP-->>Agent: result summary
    end
```

## Why a local model for both embeddings and generation

The RAG pipeline's embedding step uses Spring AI's `TransformersEmbeddingModel` — an ONNX model
(`all-MiniLM-L6-v2`) that runs in-process, no API key, no external call per chunk embedded.
Generation runs through Spring AI's Ollama integration (`llama3.2:3b`, pulled automatically on
first startup, served by the `ollama` container) rather than a hosted model — this sandbox
originally used Anthropic's API for generation (embeddings were always local, since Anthropic
doesn't expose an embeddings endpoint) but moved to a fully local stack so the entire platform,
AI included, runs end-to-end with zero API keys and zero per-request cost. `AssistantService`
doesn't hardcode either choice: `ChatClient.Builder` is Spring AI's abstraction over the model
provider, so swapping back to a hosted model (Anthropic, OpenAI, Bedrock, …) is a dependency and
config change, not a rewrite. The trade-off actually taken, named plainly: CPU-only local
inference is noticeably slower and more memory-constrained than a hosted API under load — real
in this project's own E2E suite, which occasionally shows a slow/failed generation call under
back-to-back real-LLM test runs. That's the cost of the zero-dependency choice, not something to
paper over.
