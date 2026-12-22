# Interview Q&A

Model answers written to be said out loud, not read verbatim — know the shape of the answer and
the file it points to, then explain it in your own words.

---

## System design

**Q: Walk me through what happens when a client submits the same payment request twice with the
same Idempotency-Key.**
A: `PaymentController` reads the raw body and the key, and `PaymentService.createPayment` first
calls `IdempotencyService.reserve`. On the first call, that inserts an `IN_PROGRESS` row keyed by
the Idempotency-Key and the request succeeds normally through the gateway call and persistence.
On the second, identical call, `reserve` finds the existing row, confirms the request fingerprint
matches, sees it's `COMPLETED`, and returns the *cached* response immediately — the Stripe gateway
is never called a second time, and no second `Payment` row is created. (`IdempotencyService.java`)

**Q: What if the two duplicate requests arrive concurrently, a few milliseconds apart?**
A: The first `reserve` call's insert succeeds; the concurrent second one hits a unique-constraint
violation on the Idempotency-Key column and gets a `409 REQUEST_IN_PROGRESS` instead of silently
racing past the first — the DB's uniqueness constraint is what actually prevents the race, not
application-level locking.

**Q: What if the server crashes right after reserving the key but before completing it?**
A: The `IN_PROGRESS` row has a `leaseExpiresAt` (30s). A client retrying after that window sees
the stale `IN_PROGRESS` row, notices the lease has expired, and "steals" it — reserves again with
a fresh lease and actually retries the operation, instead of being stuck returning 409 forever.

**Q: Why is the database transaction split into two separate short transactions instead of one
transaction around the whole request?**
A: The slow part — the gateway call — sits in the middle, outside any transaction. Wrapping the
whole thing in one transaction would hold a row lock on the idempotency record for however long
Stripe takes to respond, which is bad for throughput and makes the request's latency directly
couple to the lock-hold time of every other request touching that row.

**Q: Explain the transactional outbox pattern and why you need it at all.**
A: Saving a row to Postgres and publishing a message to Kafka are two separate systems with no
shared transaction. If you call `save()` then `kafkaTemplate.send()` as two sequential operations,
a crash between them either loses the event (if the process dies after save, before send) or
publishes an event for a write that never committed (if send happens before an outer rollback).
The outbox pattern writes the event as a row in the SAME database transaction as the business
write, so they're atomic by construction, then a separate poller publishes it afterward. (See
`OutboxEvent.java`, `OutboxPublisher.java`.)

**Q: What's the downside of the outbox pattern, and what's the alternative?**
A: You get at-least-once delivery, not exactly-once — the publish step can still fail or crash
after the Kafka ack but before marking the row published, causing a redelivery. Every consumer
has to dedupe. The alternative is CDC (e.g. Debezium reading Postgres's WAL) which removes the
polling query and its latency, at the cost of running an extra always-on component.

**Q: How do you guarantee a Kafka consumer doesn't double-process a redelivered event?**
A: Every consumer (`ledger-service`, `notification-service`, refund-service's compensation
consumer) has a `processed_events` table. The check-and-insert of the event id happens in the
SAME transaction as the side effect it causes, so a crash can't leave the "processed" marker
written without the side effect, or vice versa.

**Q: Why does the refund flow call payment-initiation-service synchronously instead of listening
for a payment event?**
A: Validating a brand-new refund request needs a fresh, right-now answer — "does this payment
exist, is it in a refundable state, how much has already been refunded." That's a
read-then-decide step. Events are for propagating a fact *after* a decision is made, not for
making the decision itself. (`PaymentServiceClient.java` in refund-service.)

**Q: What happens if payment-initiation-service is down when refund-service tries to validate a
refund?**
A: `PaymentServiceClient.getPayment` is wrapped in a Resilience4j circuit breaker
(`paymentServiceLookup`). If payment-initiation-service is unhealthy, calls fail fast once the
breaker opens instead of piling up refund-service's own threads waiting on a dead dependency — the
refund request fails with a clear 503 rather than hanging.

**Q: Explain the refund saga and its compensation step.**
A: It's choreographed, not orchestrated — no central saga coordinator. refund-service calls the
gateway, and on success emits `RefundSucceeded`. ledger-service reacts to that by checking
whether the merchant's receivable balance actually covers the refund before posting entries. If
it doesn't (which should never normally happen — it's a safety net for a bug or race), it refuses
to post and instead emits `RefundLedgerRejected`. refund-service reacts to THAT by flipping the
refund to `FAILED_COMPENSATED` and alerting. The ledger itself never goes wrong — it simply never
posted bad entries — so the compensation is really "stop lying about this one refund's status,"
not "undo the ledger."

**Q: Why not just use a 2-phase commit across refund-service and ledger-service instead?**
A: 2PC needs both participants to support a distributed transaction coordinator and blocks if
either side is unavailable mid-commit — exactly the kind of coupling an event-driven system is
trying to avoid. The saga trades strict atomicity for eventual consistency plus an explicit,
code-level compensating action, which is the standard trade-off in distributed systems without a
shared transaction manager.

**Q: Why does your circuit breaker ignore CardDeclinedException?**
A: Because a card decline is a normal business outcome about one customer's card, not evidence
the gateway itself is unhealthy. If the breaker counted declines as failures, a wave of
intentionally-declined test cards (or just an unlucky batch of real declines) would trip the
breaker and block *every other customer's* good card from being charged. Only
`PaymentGatewayException` — timeouts, 5xx, connection failures — counts toward it.
(`application.yml`, `resilience4j.circuitbreaker.instances.stripeGateway.ignore-exceptions`.)

**Q: Why is the Resilience4j-annotated method on its own bean (`ResilientStripeGateway`) instead
of directly on `PaymentService`?**
A: Resilience4j's `@CircuitBreaker`/`@Retry` annotations work through a Spring AOP proxy. If
`PaymentService` called its own annotated method (`this.charge(...)`), that's a direct Java method
call that never goes through the proxy — the annotation would silently do nothing. Putting it on
a separate injected bean forces the call to go through the proxy.

**Q: How would you scale the ledger-service's Kafka consumption if payment volume grew 100x?**
A: Partition the topics by aggregate id (payment/refund id) so all events for one payment land on
the same partition (preserving per-payment ordering) while different payments can be processed in
parallel across partitions and consumer instances. The `processed_events` dedupe check already
makes each consumer instance safe to run with more than one replica.

---

## Payments domain

**Q: Why double-entry rather than just a `balance` column on a customer record?**
A: A single mutable balance column can't prove it's correct — a bug that increments the wrong
account, or a crash mid-update, just silently drifts. Double-entry makes every movement a pair of
entries (debit one account, credit another) that must net to zero; `LedgerPostingService` posts
both sides of every movement in the same transaction, so "money appeared from nowhere" becomes
structurally impossible, not just unlikely. (`LedgerEntry.java`, `LedgerPostingService.java`.)

**Q: Walk me through your account model.**
A: Two account types: `CASH` (the platform's own clearing account) and
`MERCHANT_RECEIVABLE:<customerId>` (what's owed to/by a given customer). A successful payment
debits CASH and credits the customer's receivable; a successful refund is the mirror image —
debit the receivable, credit CASH. It's intentionally simplified (no real chart of accounts
table) for a portfolio-scale system, but the double-entry invariant itself is real.

**Q: How do you compute an account's balance, and what's the scaling concern?**
A: `LedgerEntryRepository.balanceFor` sums signed amounts (credits positive, debits negative) for
an account on every read — correct, but it recomputes from the full history every time. At real
scale you'd introduce a materialized running balance updated transactionally alongside each new
entry, which is the standard ledger-system optimization once that `SUM` query stops being cheap.

**Q: How do you prevent a payment from being refunded for more than it was charged?**
A: `RefundService.validateRefundable` sums all previously `SUCCEEDED` refunds for that payment id
and rejects the new request if the total would exceed the original payment's amount — checked
synchronously, before the gateway is ever called, so an invalid refund never reaches Stripe.

**Q: What does "sandbox/test-mode only" actually mean in this system, concretely?**
A: Every `Payment` is created with `testMode=true` by construction
(`new Payment(..., testMode=true)` in `PaymentService`), and the default gateway adapter
(`SimulatedStripeGatewayClient`) never calls a real API at all — it's a deterministic, in-process
simulation keyed off conventions in the test payment-method token. Flipping
`payflow.stripe.mode=live` switches to `RealStripeGatewayClient`, which refuses to even start
unless the configured secret key begins with `sk_test_` — a hardcoded guard against accidentally
pointing this project at a live Stripe account.

---

## Kafka / event-driven architecture

**Q: Why Kafka instead of, say, RabbitMQ or just database polling?**
A: Kafka's retained, ordered, partitioned log is a good fit for this system's actual need: every
service that cares about a payment or refund's outcome (ledger, notifications) needs to see the
same sequence of facts, potentially replayed if a new consumer joins later, with ordering
preserved per aggregate. A queue (Rabbit) models point-to-point work distribution more naturally;
here, multiple independent consumers need the *same* event stream, which is Kafka's actual sweet
spot.

**Q: What does your EventEnvelope look like, and why isn't the payload a shared Java class across
services?**
A: `EventEnvelope` (in `common`) carries `eventId`, `eventType`, `aggregateId`, `correlationId`,
`occurredAt`, and an opaque `payload` string. The payload is intentionally NOT bound to a shared
Java class between producer and consumer modules — sharing a domain class across a Kafka topic
boundary recreates tight coupling between services that are supposed to be independently
deployable. Each consumer defines its own small local DTO matching the JSON shape it needs. In a
larger system this boundary is exactly where a schema registry (Avro/Protobuf with compatibility
checking) would enforce the contract instead of "it happens to match."

**Q: What guarantees do you get from Kafka here, and what do you have to build yourself?**
A: Kafka guarantees ordered, durable delivery within a partition, at-least-once by default. What
it does NOT give you for free: exactly-once application-level effects (you build that with
`processed_events` dedupe), and atomicity between your database write and the publish (you build
that with the outbox). Kafka is the transport; the correctness is application-layer.

**Q: How do you handle a message that keeps failing to process (a "poison pill")?**
A: `DefaultErrorHandler` with an `ExponentialBackOff` (500ms, doubling, capped at 10s, giving up
after 30s total) retries a few times, then `DeadLetterPublishingRecoverer` republishes the
message to a `.dlt` topic instead of blocking the partition forever or dropping it. Someone (or an
alert) has to look at the DLT — the system refuses to silently lose the event, but also refuses
to let one bad message stall every other message behind it on the same partition.

---

## AI / RAG

**Q: What makes your RAG pipeline different from "put some docs in a vector database and search
them"?**
A: Two things. First, it's tool-augmented: before searching, it tries to resolve a real
transaction id and fetch that payment's ACTUAL failure code from payment-initiation-service, and
uses that live fact both to steer the retrieval query and as grounding in the prompt — "why did
payment X fail" is answered based on what actually happened to X, not just semantic similarity to
the question's wording. Second, it has an enforced hallucination guard: if nothing clears a
similarity threshold (0.45) and there's no exact failure-code match, it returns "I don't have
enough information" and never calls the LLM at all.

**Q: Why not just always ask the LLM and let it say "I don't know" if it's unsure?**
A: Because that relies on the model's own judgment about its own uncertainty, which LLMs are
famously unreliable at — they tend to produce a fluent, plausible-sounding answer regardless. The
guard here is enforced in code, before the prompt is even built: if retrieval didn't find
anything confident, the LLM is never invoked.

**Q: Why use a local ONNX model for embeddings but Anthropic's API for generation?**
A: Anthropic doesn't offer an embeddings endpoint at all. Spring AI's `TransformersEmbeddingModel`
runs `all-MiniLM-L6-v2` in-process via ONNX — no API key, no external call, no per-document cost
— which is also why ingestion has zero external dependency. Generation (the part that actually
needs a strong language model) goes through Claude via `ChatClient`.

**Q: How do you keep ingestion from creating duplicate vector-store rows every time the service
restarts?**
A: Each document's id is a deterministic UUID derived from its filename
(`UUID.nameUUIDFromBytes`), not a random one. Re-running ingestion is therefore a safe upsert —
the same idempotency principle used throughout the rest of the platform, applied to the ingestion
step too.

**Q: What's in `SearchRequest` and how do you decide top-k and the similarity threshold?**
A: `topK=3`, `similarityThreshold=0.45`, built via Spring AI's `SearchRequest.builder()`. If
semantic search alone comes back empty but a live failure code is known, there's a second,
precise attempt using `filterExpression("failureCode == '<code>'")` as an exact-match safety net
before giving up — hybrid semantic-then-exact retrieval rather than semantic-only.

**Q: What would you change about this RAG setup for a 10,000-document corpus instead of 6
runbooks?**
A: Each runbook currently embeds as a single chunk because they're short. At real scale I'd add
Spring AI's `TokenTextSplitter` to chunk documents to the embedding model's effective context
window with overlap, so a resolution step is never cut mid-sentence, and I'd reconsider whether a
local ONNX model's throughput is still adequate or whether a hosted embeddings API becomes worth
the per-call cost at that volume.

---

## MCP

**Q: What is MCP, and why wrap these capabilities in it instead of just exposing more REST
endpoints?**
A: MCP (Model Context Protocol) is a standard way for an AI client (Claude Desktop, etc.) to
discover and call "tools" with typed parameters and descriptions, over a transport the client
already speaks — it means any MCP-compatible agent can use these tools with no custom integration
code on the client side. The tools themselves are thin facades over the existing REST APIs; MCP is
the discovery/invocation protocol, not a reimplementation of the business logic.

**Q: Why does `refund_sandbox_payment` check `testMode` itself instead of trusting
refund-service's own validation?**
A: Defense in depth. refund-service does validate the payment is `SUCCEEDED` and the amount is
refundable — but an AI-facing boundary that hands out the ability to move money should never
assume an invariant holds just because it's enforced somewhere else today. If refund-service's
validation ever changed, the MCP server's own independent check is what keeps "an AI agent can
never refund a non-test payment" true regardless.

**Q: How do you prevent an AI agent from accidentally double-refunding by calling the tool twice?**
A: The tool derives its own `Idempotency-Key` deterministically from its arguments
(`UUID.nameUUIDFromBytes(transactionId + amount + reason)`), not randomly. Two identical calls —
whether from the agent's own retry logic or a mistake — produce the same key, so
refund-service's idempotency layer absorbs the duplicate instead of issuing a second refund.

**Q: What tools does the MCP server expose, and what does each one actually touch?**
A: `get_transaction_status` and `list_failed_payments` (read-only, payment-initiation-service),
`get_failure_runbook` (exact, no-LLM lookup against the RAG service's vector store by metadata),
`ask_payment_assistant` (the full RAG pipeline), and `refund_sandbox_payment` (the one tool that
can change state, and the only one with its own independent safety check).

---

## Observability

**Q: How does a single request's trace survive the jump from a synchronous HTTP call to an
asynchronous Kafka event?**
A: The correlation id is minted once, at the edge, by `api-gateway`'s `EdgeCorrelationIdFilter` —
and it deliberately overwrites any client-supplied value rather than trusting it. That id rides
in the `X-Correlation-Id` header through every synchronous hop (propagated, not re-minted, by
`common`'s `CorrelationIdFilter` in each service) and is carried inside
`EventEnvelope.correlationId` when a service publishes to Kafka, so a consumer picking up that
event later can still tie its own logs back to the originating request.

**Q: Why does only the gateway mint a fresh correlation id, instead of every service doing it if
one's missing?**
A: Trust boundary. If every service "generated one if missing," an external caller's claimed id
could be silently accepted by whichever service it reaches directly, letting unrelated traffic
masquerade as part of the same trace. Centralizing minting at the one edge all external traffic
must cross makes correlation ids trustworthy data, not just convenient labels.

**Q: What's actually in your Grafana setup, and what's the architecture?**
A: Every service exports OpenTelemetry traces directly to Tempo's OTLP endpoint (no collector in
between — deliberately simplified; a collector would earn its place once you need batching,
sampling, or fanning out to more than one backend). Metrics are scraped by Prometheus straight
from each service's `/actuator/prometheus` (Micrometer). Grafana is provisioned with both as
datasources plus a starter dashboard (request rate, p95 latency, status-code breakdown, circuit
breaker state).

---

## Behavioral — "walk me through this project"

**Q: In two minutes, what did you build and why?**
A: "An event-driven payments platform — initiation, ledger, refunds, notifications — built with
the actual correctness patterns production payment systems need: idempotency keys that survive
crashes and races, a transactional outbox so a committed payment can never lose its event, and a
choreographed saga with a real compensating action for refunds. On top of that I built an AI
assistant that answers 'why did this payment fail' by combining a live lookup of the transaction
with semantic search over failure runbooks — and it refuses to guess when it doesn't have enough
grounding — plus an MCP server that lets any AI agent investigate failures through a narrow,
independently-guarded set of tools that can never touch anything outside the sandbox."

**Q: What was the hardest part?**
A: Getting the refund saga's compensation path to be something real rather than a label. It would
have been easy to add a `FAILED_COMPENSATED` enum value and call it done. Making it mean
something required deciding exactly what CAN be compensated (the ledger, by simply never posting
bad entries) versus what CAN'T (an already-completed gateway refund), and building the actual
event (`RefundLedgerRejected`) and consumer (`RefundCompensationConsumer`) that makes that
distinction real in code.

**Q: What would you do differently, or what's the biggest simplification you'd flag to an
interviewer unprompted?**
A: One Postgres instance with one database per service, instead of fully isolated
infrastructure per service — a deliberate scope cut for a portfolio system, not something I'd
defend at production scale. I'd also flag the ledger's `balanceFor` query (a live `SUM` over all
entries) as the first thing I'd optimize with a materialized running balance before this handled
real transaction volume.

**Q: How is this different from your Deployment Center work (or other production experience)?**
A: It's a from-scratch demonstration of the same instincts — idempotency, observability,
correctness under failure — applied to a domain (payments) and a toolchain (event-driven
microservices + applied AI) that let me show system design judgment end-to-end, from the data
model through the saga to the AI-agent boundary, without being constrained by an existing
codebase's prior decisions.
