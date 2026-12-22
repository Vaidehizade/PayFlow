# Differentiators — "why this isn't just another CRUD payments app"

A typical portfolio payments project: a `POST /payments` endpoint, a database row, maybe a
webhook. It demonstrates you can call an SDK and write a REST controller. PayFlow is built to
demonstrate something more specific: **the judgment to handle correctness, failure, and AI-agent
access the way a real payments team has to.** Concretely:

1. **Idempotency is implemented as a reserve/complete protocol with lease expiry, not a
   `@Cacheable` annotation.** It survives a crash mid-request and handles concurrent duplicate
   requests without holding a database transaction open across an external HTTP call. See
   `docs/03-system-design-principles.md#1-idempotency-keys-safe-retries`.

2. **The transactional outbox is real, not a diagram.** Every event this system emits comes from
   a row that was committed in the same transaction as the fact it describes — there is no code
   path where a payment can be "saved" without its event eventually reaching Kafka, and no code
   path where an event can be published for a write that got rolled back.

3. **The refund saga has an actual compensating action, not just a status enum with a scary
   name.** `FAILED_COMPENSATED` exists because `RefundCompensationConsumer` really does run, really
   does react to a real `RefundLedgerRejected` event, and really does stop the ledger from ever
   posting bad entries. You can trace the whole path in the code, not just in the architecture
   doc.

4. **The RAG assistant is tool-augmented, not generic doc search.** "Why did payment X fail"
   gets an answer grounded in payment X's *actual* failure code (a live cross-service lookup),
   combined with the matching runbook — not just whichever runbook sounds closest to the words in
   the question. And it has a real hallucination guard: below a similarity threshold, it says "I
   don't know" and never calls the LLM, instead of generating a fluent guess.

5. **The MCP server treats AI-agent access as a security boundary, not a convenience layer.**
   `refund_sandbox_payment` independently re-verifies the payment is in test mode before acting —
   defense in depth, not "the service below already checks this." No tool in this server can
   touch anything outside the sandbox, by construction, not by policy.

6. **Every Kafka consumer in the system dedupes by event id, consistently, because the system
   is honest about at-least-once delivery** rather than assuming happy-path exactly-once and
   hoping it holds.

7. **Resilience policy distinguishes a business outcome from an infrastructure fault.** A flood
   of declined test cards will never trip the circuit breaker that protects against a genuinely
   unhealthy gateway — a detail most "I added a circuit breaker" projects get wrong by configuring
   it to count every exception type as a failure.

8. **It runs end-to-end with zero external accounts required**, via a simulated Stripe gateway, a
   local ONNX embedding model, and a local Ollama LLM for generation — and the exact same code
   path supports flipping one env var to hit the real Stripe test-mode API, which is what you'd
   actually say in an interview when asked "is this really integrated with Stripe?"

9. **The fraud check fails OPEN, and that choice is deliberate and logged, not an oversight.**
   `ResilientFraudGateway` wraps the call to fraud-service in a circuit breaker whose fallback
   *allows* the payment through when fraud-service is unreachable — the opposite of the Stripe
   gateway's fallback, which marks the payment failed. Most portfolio projects either don't make
   this choice explicitly or make it the same way everywhere out of habit; here it's reasoned
   per-dependency (a scoring outage isn't evidence a *specific charge* is risky, so blocking every
   charge in the platform on it is the worse failure mode) and the fallback logs a WARN every
   time, so the trade-off is auditable, not silent.

10. **The webhook signature is real HMAC-SHA256 over the actual payload, verified in the test
    suite by recomputing it independently** (`WH-03` in `infra/e2e-tests.sh`) — not just asserting
    a header exists. Per-subscription secrets, shown exactly once at creation (same as
    Stripe/GitHub), with a bounded-retry delivery log that distinguishes "we tried and the
    merchant's endpoint is down" from "we never tried."

11. **The gateway's JWT filter is a real trust-boundary mechanism, demonstrated completely, with
    its edge case handled rather than ignored.** Every route is gated except login itself — and
    the one place a header-only check would have silently broken a real feature (the live
    notifications SSE stream, via the browser's `EventSource`, which cannot set custom headers
    at all) has an explicit, narrow, documented fallback (a `?token=` query parameter) rather than
    either a security hole (exempting the whole route) or a broken feature.

12. **The complete history of every AI-agent action is a queryable fact, not a claim.** Every MCP
    tool call — successful or refused — is written to an audit table, including
    `refund_sandbox_payment`'s own refusals. "Here's everything an AI agent has ever done in this
    system" is something you can actually run `GET /mcp/invocations` and show, not something the
    architecture doc merely asserts.

## The one-line pitch

"I built an event-driven payments platform with the same correctness patterns (idempotency,
outbox, saga compensation) a real payments team uses, added the things a real platform can't
skip (a JWT-gated gateway, a fraud check with an explicit fail-open decision, signed webhooks,
a live activity feed), then gave an AI agent a narrow, guarded, fully-audited window into
investigating and fixing failures in it — and made sure the AI parts have the same discipline
about refusing to guess that the payments parts have about refusing to double-charge."

## What this is (and isn't) — said plainly

This demonstrates production-grade **patterns**. It is not a bank-deployable **product**. Taking
this to production for real users would need, at minimum: PCI-DSS certification (this never
touches real card data, by design, so it currently needs none), a banking license or a
Banking-as-a-Service partner, real fraud/AML systems (not an amount threshold and a velocity
counter), SOC2 and a real penetration test, 24/7 on-call, and legal/compliance review of every
regulated flow. None of that is a code change — it's organizational, and it's worth saying
out loud rather than letting "production-grade patterns" imply "production-ready" by omission.
