# System Design Principles

Each section: the problem it solves, what PayFlow actually does about it (with file references),
the alternative considered, and the trade-off made. This doc is written to be read before an
interview, not just skimmed.

## 1. Idempotency keys (safe retries)

**Problem.** A client retries a POST (network blip, double-click, a mobile app's "tap again"
button) and the server has no way to know "this is the same logical request" vs. "charge the
card again."

**What PayFlow does.** `payment-initiation-service` and `refund-service` both require an
`Idempotency-Key` header. See
`payment-initiation-service/src/main/java/com/payflow/payment/idempotency/IdempotencyService.java`:

- **Reserve, then complete, in two separate short transactions** — not one transaction spanning
  the whole request. The reservation (`IN_PROGRESS` row, unique on the key) happens before the
  slow external gateway call; completion (final response cached against the key) happens after.
  This means the database transaction is never held open across an HTTP call to Stripe.
- **A request fingerprint, not just the key.** The key is hashed together with the raw request
  body (`RequestFingerprint.sha256`, in `common`). Reusing a key with a *different* body is a 409
  `IDEMPOTENCY_KEY_REUSED`, not a silently wrong cached response.
- **A lease, not a permanent lock.** If the process crashes between reserving and completing, the
  `IN_PROGRESS` row has a `leaseExpiresAt`. A later retry with the same key is allowed to steal an
  expired lease and actually retry the operation, instead of being stuck in `409 CONFLICT`
  forever.

**Alternative considered.** Holding one DB transaction open for the whole request (reserve +
gateway call + complete). Simpler to write, but it means a slow gateway call holds a row lock the
whole time, and a crash mid-call leaves the transaction to roll back with no record the attempt
ever happened — the opposite of what idempotency is for.

## 2. Transactional outbox (no dual-write problem)

**Problem.** "Save to the database" and "publish to Kafka" are two different systems. If you do
them as two separate calls, either one can succeed while the other fails — you either lose the
event or publish an event for a write that got rolled back.

**What PayFlow does.** See `payment-initiation-service/.../outbox/OutboxEvent.java` and
`OutboxPublisher.java`: the business row (`Payment`) and an `OutboxEvent` row are written in the
same `@Transactional` method (`PaymentPersistenceService.saveWithOutboxEvent`). A separate
`@Scheduled` poller reads `PENDING` rows and publishes them to Kafka, marking them `PUBLISHED`
only after the broker acks. If the process dies between the Kafka ack and the status update, the
same event republishes on restart — delivery is **at-least-once**, which is why every consumer
dedupes by event id (see #4).

**Alternative considered.** Change Data Capture (Debezium reading the DB's write-ahead log) gets
the same guarantee without a polling query or the small publish-latency tax, at the cost of an
extra always-on component watching the database. For this system's scale, a poller is simpler to
run and explain; CDC is the right call once publish latency or poll overhead actually matters.

## 3. Choreographed saga with real compensation

**Problem.** A refund spans two services (refund-service calls the gateway; ledger-service
records the money movement) with no distributed transaction tying them together. What happens if
the gateway step succeeds but the ledger step can't be applied?

**What PayFlow does.** See `ledger-service/.../LedgerPostingService.postRefundSucceeded` and
`refund-service/.../saga/RefundCompensationConsumer.java`. The flow is choreographed (each
service reacts to events, no central orchestrator):
`RefundRequested → gateway call → RefundSucceeded → ledger checks the receivable balance`.
If the balance can't cover it (a bug, a race — this should never normally happen, but the check
exists so that if it does, it's safe), ledger-service **never posts the bad entries** and instead
publishes `RefundLedgerRejected`. refund-service reacts to that by marking the refund
`FAILED_COMPENSATED` and emitting `RefundCompensated` for notification-service to alert on.

The honest point to make in an interview: you cannot "undo" a Stripe refund that already
succeeded. Compensation here doesn't try to — it compensates the one thing that CAN be kept
correct (the ledger, by simply never posting the bad entries) and loudly flags the one thing that
can't be automatically fixed (this specific refund record) for manual reconciliation, instead of
silently pretending everything is consistent.

## 4. Event-driven consistency + consumer idempotency

**Problem.** At-least-once delivery (from #2) means every consumer can see the same event twice.

**What PayFlow does.** Every consumer — `ledger-service`, `notification-service`,
`refund-service`'s compensation consumer — has its own `processed_events` table, and checks +
inserts the event id **in the same transaction** as the work the event causes. A redelivered
event is a guaranteed no-op, not a "probably fine" no-op.

**Alternative considered.** Kafka transactions / exactly-once semantics (EOS) push this guarantee
into the broker, but only for Kafka-to-Kafka pipelines — once a consumer's side effect is a
database write (as it is for every consumer here), you still need idempotent writes at the
application layer regardless of what the broker guarantees. The `processed_events` pattern is the
one that actually covers this system's real side effects.

## 5. Retry, circuit breaker, and knowing the difference between a business failure and a fault

**Problem.** Naive retry-everything logic treats "the card was declined" the same as "the gateway
timed out" — and a circuit breaker that counts declines as failures will trip and block *every*
customer's good card just because a lot of bad test cards were declined in a row.

**What PayFlow does.** `CardDeclinedException` (business outcome) is explicitly excluded from
both the Resilience4j retry and circuit-breaker configuration
(`payment-initiation-service/src/main/resources/application.yml`,
`resilience4j.circuitbreaker.instances.stripeGateway.ignore-exceptions`). Only
`PaymentGatewayException` (timeouts, 5xx, network errors) counts as a fault. The annotated method
lives on its own bean (`ResilientStripeGateway`), not as a method on `PaymentService`, because
Resilience4j's annotations work through a Spring AOP proxy and self-invocation bypasses proxies
entirely — a classic gotcha worth knowing cold.

**Alternative considered.** One generic "retry on any exception" policy is less code but actively
wrong here: retrying a card decline doesn't help (the bank already made its decision) and
miscounting declines as infrastructure failures creates false alarms exactly when the system is
healthy.

## 6. Tool-augmented RAG with a hallucination guard

**Problem.** Generic RAG ("embed some docs, answer questions against them") produces confident,
fluent, sometimes-wrong answers — a model will produce *a* plausible answer even when nothing it
retrieved actually supports it.

**What PayFlow does.** See `rag-assistant-service/.../assistant/AssistantService.java`:

- **Live data, not just text search.** Before touching the vector store, the service tries to
  resolve a real transaction id and fetch its *actual* failure code from
  payment-initiation-service. That code both enriches the retrieval query and is injected
  directly into the prompt.
- **A hard similarity threshold, checked before any LLM call.** Below `SIMILARITY_THRESHOLD`
  (0.45) with no exact failure-code match either, the service returns "I don't have enough
  information" and **never calls Claude at all** — the discipline is enforced in code before the
  prompt is built, not hoped for via prompt wording.
- **Deterministic, idempotent ingestion.** Each runbook's vector-store id is a UUID derived from
  its filename (`UUID.nameUUIDFromBytes`), so re-running ingestion on every restart upserts
  instead of duplicating rows.

**Alternative considered.** A generic "QuestionAnswerAdvisor" (Spring AI's built-in RAG advisor)
would have been less code, but it only does generic retrieval — it has no way to combine a live
service-to-service lookup with the vector search, which is the entire point of this assistant.

## 7. MCP tool guardrails (defense in depth for AI-agent access)

**Problem.** Giving an AI agent "tools" to call your APIs is, from a security point of view,
giving an AI agent an API client with whatever authorization that client has. If the only check
is "does this payment exist," nothing stops an agent from refunding a real transaction if one
ever existed in this system.

**What PayFlow does.** `mcp-server/.../tools/PayflowMcpTools.refundSandboxPayment` independently
re-checks `payment.testMode()` before calling refund-service — even though, today, every payment
in this system is test-mode by construction and the check can never actually fail. That's
deliberate: the MCP boundary should never rely solely on an invariant holding upstream. It also
derives the refund's `Idempotency-Key` deterministically from its own arguments
(`transactionId:amount:reason`), so an agent calling the tool twice — by mistake, or via its own
retry logic — can't cause a double refund.

**Alternative considered.** Trusting refund-service's own validation (it does check the payment
is `SUCCEEDED` and the amount doesn't exceed what's refundable) and skipping the test-mode
re-check in the MCP layer. That's one fewer check to write, and it's exactly the kind of "the
layer below will catch it" reasoning that turns into an incident once someone changes what the
layer below actually enforces.

## 8. Observability: correlation ids and distributed tracing

**Problem.** In an event-driven, multi-service system, "what happened to this one request" means
correlating log lines and traces across five or six processes.

**What PayFlow does.** `api-gateway`'s `EdgeCorrelationIdFilter` mints a fresh correlation id for
every request crossing the edge — and explicitly **overwrites** any client-supplied
`X-Correlation-Id` rather than trusting it, because the gateway is the trust boundary: only the
edge mints, every internal service just propagates (`common`'s `CorrelationIdFilter`). The same
id rides into the Kafka `EventEnvelope.correlationId`, so a trace survives the sync-to-async
boundary too. Every service exports OpenTelemetry traces straight to Tempo (see
`infra/docker-compose.yml`), visualized in Grafana alongside Prometheus metrics scraped from each
service's `/actuator/prometheus`.

## 9. API Gateway as the single, rate-limited entry point

**Problem.** Without a single front door, every client needs to know 7 different service
hostnames, and there's nowhere central to apply cross-cutting policy (rate limiting, auth, in a
real system).

**What PayFlow does.** `api-gateway` (Spring Cloud Gateway, reactive/WebFlux) routes
`/api/payments/**`, `/api/ledger/**`, `/api/refunds/**`, `/api/notifications/**`, and
`/api/assistant/**` to their respective services, and rate-limits the two write paths
(`payments`, `refunds`) with a Redis-backed token bucket (`RedisRateLimiter`) keyed by caller
address — centralizing the limit across every gateway instance instead of per-instance in memory.

## Capacity and scale (back of the envelope)

This system is built and sized for a portfolio demo, not production load — worth saying that
plainly in an interview rather than overclaiming. But the numbers are still worth having ready:

- A single-partition Kafka topic here comfortably handles thousands of events/sec; this system's
  demo load is nowhere near that ceiling. Partitioning by `aggregateId` (payment or refund id) is
  what would let `ledger-service` scale out consumers while still processing all events for one
  payment in order.
- The outbox poller runs every 500ms and reads up to 100 rows per poll — fine until publish
  throughput requirements exceed ~200 events/sec on one instance, at which point you'd shard the
  outbox table or move to CDC (see #2).
- Postgres with one lightweight table per concern (payments, outbox, idempotency keys) scales
  vertically far past what a demo needs; the first real scaling question in a production version
  of this system would be the ledger's `balanceFor` query (currently a live `SUM` over all
  entries for an account) — that's the natural place to introduce a materialized running balance
  updated transactionally alongside each entry, rather than recomputing it from scratch per read.
