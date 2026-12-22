# User Scenarios

`docs/08-test-plan.md` tests the system from the API down. This doc tests it from the *person*
down — five personas, each with the journeys they'd actually have, written Given/When/Then so
they double as a manual UAT script. Where a scenario is already covered by an automated check,
the row says which one (`E2E:` an ID from `e2e-tests.sh`, `UNIT:` a JUnit test, `MANUAL:` not yet
automated — walk it by hand in the dashboard at http://localhost:5173).

## Persona 1 — Customer checking out

A person paying a merchant that uses PayFlow. In this project the dashboard's "Payments" tab
stands in for that merchant's checkout page.

**US-01 — A normal purchase succeeds**
- **Given** I'm checking out for $25.00
- **When** I enter my customer id and amount, pick `pm_card_visa`, and click **Charge**
- **Then** I see the payment appear with status `SUCCEEDED` and a gateway reference id, and (per
  NOTIF-01) a confirmation notification was recorded for me
- *E2E: PAY-01, NOTIF-01*

**US-02 — My card is declined, and the reason is specific, not generic**
- **Given** my bank won't authorize this card
- **When** I pick `pm_card_declined` and click **Charge**
- **Then** I see `FAILED` with failure code `card_declined` — not a generic "something went
  wrong" — and (per NOTIF-02) I'm notified with that same reason
- *E2E: PAY-04, NOTIF-02*

**US-03 — I retry with a different card after a decline**
- **Given** US-02 just failed
- **When** I switch the payment method to `pm_card_visa` and click **Charge** again
- **Then** this second, distinct attempt succeeds — it has its own id, separate from the failed
  one, and nothing about the earlier decline blocks it
- *MANUAL — walk both steps in the dashboard; each Charge click generates a fresh request, so
  there's nothing to automate beyond PAY-01 + PAY-04 already passing independently*

**US-04 — I double-click "Charge" because the page feels slow**
- **Given** I've just clicked Charge and the request hasn't returned yet
- **When** I click it again before it finishes
- **Then** nothing happens on the second click — the button reads "Charging…" and is disabled
  the instant the first click registers, so a second physical click can't fire a second request
- *MANUAL (UI-level): confirmed in code — `PaymentsPage.jsx`'s submit button sets
  `disabled={submitting}` synchronously in `handleSubmit`. Distinguish this from PAY-02: that
  test proves what happens if the same logical request is retried at the network layer with the
  same Idempotency-Key (e.g. your own retry code after a timeout) — a different protection for a
  different cause of "sent twice."*

**US-05 — I ask for a refund on something I bought**
- **Given** US-01's payment succeeded
- **When** I click **Refund** next to it
- **Then** it shows "Refunding…", then the row shows "refunded" and the Refund button is gone —
  I can't click it again from here
- *E2E: REF-01. The button disappearing is a UI-level behavior confirmed in
  `PaymentsPage.jsx`'s `_refunded` flag, not itself exercised by the API-level E2E suite.*

**US-06 — I (or a bug, or two browser tabs) try to refund the same payment twice at the API
level, bypassing the UI's one-click-then-hide protection**
- **Given** a payment has already been fully refunded
- **When** a second refund request for it reaches the API directly (not through this dashboard,
  which already prevents the click)
- **Then** it's rejected with a clear "exceeds remaining refundable amount" error, not a second
  refund — the real protection is server-side, the UI hiding the button is just a nicety
- *E2E: REF-03*

**US-07 — My card has no funds**
- **Given** my card is maxed out or empty
- **When** I pick `pm_card_insufficientfunds` and click **Charge**
- **Then** I get `FAILED` / `insufficient_funds` — distinct from a flat decline, so support (or
  the assistant) can tell me the right next step (try again after payday, not "contact your
  bank")
- *E2E: PAY-05*

**US-08 — My payment gets flagged as possible fraud**
- **Given** the issuer's risk model doesn't like this transaction
- **When** I pick `pm_card_fraud` and click **Charge**
- **Then** it's blocked outright with `fraud_suspected` — and per the `fraud_suspected.md`
  runbook, nothing in this system will auto-retry a fraud flag, because retrying looks exactly
  like the velocity pattern that caused the flag in the first place
- *E2E: PAY-06*

## Persona 2 — Support agent handling a complaint

Someone who didn't build this system, fielding "my payment didn't go through, why?"

**US-09 — A customer calls; I look up what actually happened**
- **Given** a customer gives me their payment id
- **When** I go to the Assistant tab, type "why did this payment fail?", and paste their payment
  id into the transaction-id box, then click **Ask**
- **Then** I get back the transaction's *real* status and failure code (not a guess), the
  relevant runbook's guidance, and the sources cited by filename — I can read the runbook myself
  if I want more detail
- *E2E: RAG-05 (requires `ANTHROPIC_API_KEY` for the generated answer; the live-lookup part of
  this is exercised regardless)*

**US-10 — I ask something the system genuinely can't answer**
- **Given** a customer asks something unrelated to payments, or about a code that doesn't exist
  in any runbook
- **When** I ask the assistant anyway
- **Then** it tells me plainly it doesn't have enough information — it does not invent a
  plausible-sounding but wrong answer. This is the one behavior I'd actually want to see fail
  loudly in a demo if it ever didn't hold.
- *E2E: RAG-01 (runs with no API key at all — the refusal happens before any LLM call)*

**US-11 — I need to triage: what failed in the last day?**
- **Given** it's the start of my shift
- **When** I list recent failed payments (today, there's no dashboard button for this — it's the
  `list_failed_payments` MCP tool, or `GET /api/payments?status=FAILED`)
- **Then** I get them newest-first with their failure codes, so I can eyeball which ones are
  "normal" declines vs. a pattern worth escalating (per the runbooks' own escalation guidance —
  e.g. a spike in `fraud_suspected` for one merchant in 24h)
- *E2E: PAY-11*

## Persona 3 — Someone using an AI agent (Claude Desktop) against PayFlow's MCP server

This is the scenario the MCP server exists for: letting an AI agent investigate and act, within
guardrails, instead of a human doing every step by hand.

**US-12 — "Find a failed payment and tell me what's wrong with it"**
- **Given** Claude Desktop is configured with PayFlow's MCP server (see
  `docs/07-local-setup-and-demo.md`)
- **When** I ask it exactly that
- **Then** it calls `list_failed_payments`, picks one, calls `get_transaction_status` and/or
  `ask_payment_assistant`, and gives me a plain-English answer grounded in the real data — I
  never touched a database or an admin tool myself
- *UNIT (tool logic): the individual tool methods are exercised in `PayflowMcpToolsTest`; the
  multi-step agent reasoning itself isn't something a JUnit test or curl script can exercise —
  it requires an actual MCP client making the decision of which tools to call*

**US-13 — "Refund this payment for me" — and it's a legitimate sandbox payment**
- **Given** a SUCCEEDED, test-mode payment
- **When** I ask the agent to refund it
- **Then** it calls `refund_sandbox_payment`, and if I ask it twice by mistake (or it retries
  itself), the second call doesn't issue a second refund — it's the same deterministic
  Idempotency-Key both times
- *UNIT: `PayflowMcpToolsTest.issuesRefundWhenPaymentIsSandboxAndSucceeded`*

**US-14 — "Refund this payment" — but it isn't a sandbox payment**
- **Given** a payment where `testMode=false` (none exist in this demo by construction, but the
  guardrail doesn't trust that fact)
- **When** I ask the agent to refund it anyway
- **Then** the tool refuses outright — it re-checks test-mode itself rather than trusting
  refund-service already enforces it, and no refund is attempted
- *UNIT: `PayflowMcpToolsTest.refusesRefundWhenPaymentIsNotTestMode` — this is the scenario worth
  demoing out loud even though you can't literally trigger it through the dashboard: it's the
  single most important guardrail in the whole project, and it's provable in code.*

## Persona 4 — Finance / operations

**US-15 — "Do our books balance?"**
- **Given** a mix of payments and refunds have happened today
- **When** I check the `CASH` account balance and a customer's `MERCHANT_RECEIVABLE` balance
- **Then** every individual movement nets to zero across the two accounts it touched — not
  "probably," but provably, because that's what double-entry guarantees by construction
- *E2E: LED-01*

**US-16 — A refund's gateway call succeeds but the ledger can't post it**
- **Given** some bug or race lets a refund request through that would drive a receivable
  negative (can't happen today by construction, but the check exists for when "can't happen"
  turns out to be wrong)
- **When** ledger-service receives the `RefundSucceeded` event
- **Then** it refuses to post the entries, flags the refund `FAILED_COMPENSATED`, and an ops
  alert notification is generated — so a human finds out and reconciles manually instead of the
  books silently drifting
- *UNIT: `LedgerPostingServiceTest.refundExceedingReceivableBalanceIsRejectedInsteadOfPosted` —
  not practically triggerable through the dashboard since the normal validation (REF-03) catches
  the obvious case first; this test exercises the ledger's own independent safety net directly.*

## Persona 5 — A developer integrating against the PayFlow API

Not an end customer — someone building a checkout flow on top of this platform.

**US-17 — My network call times out; do I retry safely?**
- **Given** my POST to `/payments` times out client-side (I never saw the response)
- **When** I retry with the *same* Idempotency-Key and the *same* body
- **Then** I either get the original result back (if it actually succeeded server-side) or the
  request actually executes (if it hadn't) — either way, exactly once, never twice
- *E2E: PAY-02. This is the single most important integration contract in the whole API — it's
  worth testing explicitly before building anything on top of it.*

**US-18 — I made a mistake and reused a key for a different request**
- **Given** I accidentally reuse an Idempotency-Key from an earlier, different payment
- **When** I send a new request with that key but a different amount
- **Then** I get a loud `409 IDEMPOTENCY_KEY_REUSED`, not a silently wrong cached response for
  the wrong amount
- *E2E: PAY-03*

---

## How to actually run these

- **US-01, 02, 05, 07, 08** (and 03, 04 by inspection): open http://localhost:5173, use the
  Payments tab exactly as described.
- **US-09, 10**: Assistant tab, same URL.
- **US-12, 13, 14**: need an MCP client — see `docs/07-local-setup-and-demo.md` section (e) for
  the Claude Desktop config.
- **Everything with an `E2E:` tag**: already runs via `cd infra && ./e2e-tests.sh`.
- **Everything with a `UNIT:` tag**: already runs via `./mvnw test`.
