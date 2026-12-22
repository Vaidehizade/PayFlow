# Test Plan

Every test case below is implemented as an executable assertion in
[`infra/e2e-tests.sh`](../infra/e2e-tests.sh) (end-to-end, against the live Docker stack) or as a
JUnit test in the relevant module (unit-level, run by `./mvnw test`). The ID in each table is the
ID printed by the test runner, so a failing run points straight back to the row that explains it.

Run the E2E suite with the stack already up (`docker compose up -d` from `infra/`):
```bash
cd infra
./e2e-tests.sh
```

## Authentication

Every route behind the gateway except `POST /api/auth/login` itself now requires a valid JWT
(`Authorization: Bearer <token>`) — see `docs/02-architecture.md`'s security section. `e2e-tests.sh`
logs in once at the top of the run and attaches the token to every subsequent call automatically
(via a `gw_curl` wrapper) — none of the test bodies below had to be rewritten individually.

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| AUTH-01 | Login | `POST /api/auth/login` with the demo credentials | 200, returns `{token, expiresInSeconds}` |
| AUTH-02 | Login — wrong password | `POST /api/auth/login` with a bad password | 401 |
| AUTH-03 | Missing token | Any protected route, no `Authorization` header | 401 |
| AUTH-04 | Invalid token | Any protected route, `Authorization: Bearer garbage` | 401 |
| AUTH-05 | CORS preflight is never gated | `OPTIONS /api/payments` with no token | 200 — a real browser's preflight never carries the app's Authorization header, so it's exempted explicitly rather than rejected before the real request gets a chance to run |
| AUTH-06 | CORS works for the login route itself | `OPTIONS /api/auth/login` with an `Origin` header | 200 — this route is deliberately NOT a gateway route (so the JWT filter never has to special-case it), which also means a CORS policy scoped only to gateway routes never applies to it; `CorsConfig`'s plain `CorsWebFilter` is what actually covers it |

## Payment initiation

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| PAY-01 | Create a payment succeeds | POST /api/payments with `pm_card_visa` | 201, `status=SUCCEEDED`, `gatewayPaymentId` set |
| PAY-02 | Idempotent replay | Repeat PAY-01's exact request with the same `Idempotency-Key` | Identical response body (same `id`, same `createdAt`) — gateway never called twice |
| PAY-03 | Idempotency key reused with a different body | Same `Idempotency-Key` as PAY-01, different `amountMinor` | 409, `code=IDEMPOTENCY_KEY_REUSED` |
| PAY-04 | Card declined | POST with `pm_card_declined` | `status=FAILED`, `failureCode=card_declined` |
| PAY-05 | Insufficient funds | POST with `pm_card_insufficientfunds` | `status=FAILED`, `failureCode=insufficient_funds` |
| PAY-06 | Fraud suspected | POST with `pm_card_fraud` | `status=FAILED`, `failureCode=fraud_suspected` |
| PAY-07 | Currency mismatch | POST with `pm_card_currencymismatch` | `status=FAILED`, `failureCode=currency_mismatch` |
| PAY-08 | Duplicate payment (gateway-detected) | POST with `pm_card_duplicate` | `status=FAILED`, `failureCode=duplicate_payment` |
| PAY-09 | Get payment by id | GET /api/payments/{id} for PAY-01's id | 200, same payment |
| PAY-10 | Get payment — not found | GET /api/payments/{random-uuid} | 404 |
| PAY-11 | List failed payments | GET /api/payments?status=FAILED | 200, array includes PAY-04..PAY-08's ids |
| PAY-12 | Validation — missing field | POST with no `customerId` | 400 |
| PAY-13 | Gateway timeout → circuit breaker | POST with `pm_card_timeout` 6x in a row | Early calls `FAILED/gateway_unavailable`; breaker opens; later calls fail fast |

## Fraud check

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| FRAUD-01 | Amount threshold | POST a payment with `amountMinor >= 500000` | `status=FAILED`, `failureCode=fraud_blocked` — the Stripe gateway is never called for a blocked charge |
| FRAUD-02 | Velocity limit | 6 rapid payments for the same `customerId` within the 60s window | The first 5 succeed; the 6th+ comes back `fraud_blocked` |
| FRAUD-03 | Audit trail | `GET /api/fraud/checks` after FRAUD-01/02 | Contains `BLOCK` rows with the matching reason |
| (manual) | Fail-open | Stop `fraud-service`, then create a payment | Payment still succeeds — `ResilientFraudGateway`'s circuit breaker fallback allows the charge through rather than blocking all payments on an unrelated outage, logging a WARN so it's never silent |

## Ledger

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| LED-01 | Balanced entries after a payment | Compare CASH and `MERCHANT_RECEIVABLE:<customer>` balance deltas around PAY-01 | The two deltas are equal and opposite (net zero across the ledger) |
| LED-02 | Unknown account balance | GET /api/ledger/accounts/NOT_A_REAL_ACCOUNT/balance | 200, `balanceMinor=0` (no entries, not an error) |
| LED-03 | Transactions for a payment | GET /api/ledger/transactions/{paymentId} for PAY-01 | 200, 2 entries, one DEBIT one CREDIT, equal amounts |

## Refunds

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| REF-01 | Refund a successful payment | POST /api/refunds for PAY-01's full amount | 201, `status=SUCCEEDED`, `gatewayRefundId` set |
| REF-02 | Idempotent replay | Repeat REF-01 with the same `Idempotency-Key` | Identical response body |
| REF-03 | Refund exceeds remaining amount | POST a second refund for PAY-01 (already fully refunded in REF-01) | 422, `code=REFUND_EXCEEDS_PAYMENT` |
| REF-04 | Refund a non-succeeded payment | POST /api/refunds for PAY-04's (failed) payment id | 422, `code=PAYMENT_NOT_SUCCEEDED` |
| REF-05 | Ledger reversed after refund | Compare ledger balances before/after REF-01 | Receivable balance returns to its pre-payment value |
| REF-06 | Get refund by id | GET /api/refunds/{id} for REF-01 | 200, same refund |

## RAG assistant

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| RAG-01 | Hallucination guard | POST /api/assistant/ask with an off-topic question | `grounded=false`, answer says it doesn't have enough information, **no LLM call** (works with no API key) |
| RAG-02 | Exact runbook lookup | GET /api/assistant/runbooks/card_declined | 200, content mentions "card_declined" |
| RAG-03 | Runbook not found | GET /api/assistant/runbooks/not_a_real_code | 404 |
| RAG-04 | Grounded retrieval (requires `ANTHROPIC_API_KEY`) | POST /ask, "why was my card declined?" | `grounded=true`, `sources` includes `card_declined.md` |
| RAG-05 | Live transaction grounding (requires `ANTHROPIC_API_KEY`) | POST /ask with PAY-05's `transactionId` | `liveTransactionFailureCode=insufficient_funds`, cites `insufficient_funds.md` |

RAG-04/05 call the real LLM (Ollama by default, no API key needed — see
`docs/02-architecture.md`) and are the slowest checks in the suite, since local CPU-only
inference on a multi-paragraph grounding prompt takes real time; the hallucination guard
(RAG-01) and exact lookup (RAG-02/03) don't need the LLM at all and are fast.

## AI/RAG depth (Phase B)

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| RAG-06 | Multi-turn conversation memory | Two `POST /assistant/ask` calls sharing a `conversationId` | `spring_ai_chat_memory` accumulates ≥4 rows (2 user + 2 assistant turns) for that id — the plumbing, not the LLM's judgment, is what's being proven here |
| FB-01 | Submit feedback on an answer | `POST /assistant/ask`, then `POST /assistant/feedback` with the returned `questionId` | 200; feedback is stored against a real question id |
| UFC-01 | Unmatched-failure-code report is reachable | `GET /assistant/unmatched-failure-codes` | 200 — not asserting it has *rows* here, since no normal flow in this sandbox produces a failure code without a runbook (see `AssistantServiceTest.recordsAnUnmatchedFailureCodeWhenALiveCodeHasNoRunbookAtAll` for that path, which can only be exercised at the unit level) |

## Real-time

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| RT-01 | Live SSE push | Subscribe to `GET /api/notifications/stream`, then create a payment from a **separate** request | The notification for that payment arrives on the already-open stream — proof it's genuinely live, not just this session's own state |
| RT-02 | Streaming assistant answer | `POST /api/assistant/ask/stream` | Response is a sequence of SSE frames: one `"type":"meta"` (sources/confidence/grounded, known before generation starts) followed by multiple `"type":"token"` chunks |

## Webhooks

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| WH-01 | Register a subscription | `POST /api/webhooks/subscriptions {"url": "..."}` | 200; returns `id` + a `whsec_...` signing secret — the secret is only ever shown this once, same as Stripe/GitHub |
| WH-02 | Delivery fires on a real event | Register a subscription pointing at a local receiver, then create a payment | The receiver gets a POST with the event JSON as its body |
| WH-03 | HMAC signature verification | Recompute `HMAC-SHA256(body, secret)` from WH-02's delivery | Matches the `X-PayFlow-Signature` header exactly — proves the signature is genuinely derived from the per-subscription secret, not a static value |
| WH-04 | Delivery log | `GET /api/webhooks/deliveries` after WH-02 | Contains a row for that subscription with `status: SUCCEEDED` |
| WH-05 | Unsubscribe | `DELETE /api/webhooks/subscriptions/{id}` | 204; subsequent events no longer deliver to that URL |
| (manual) | Retry on a dead endpoint | Register a subscription against an unreachable URL, trigger an event | Delivery log shows `status: FAILED` with `attemptCount: 3` — bounded retry, no circuit breaker (a dead merchant endpoint isn't evidence our own infra is unhealthy) |

## API Gateway

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| GW-01 | CORS preflight from the dashboard's origin | OPTIONS /api/payments with `Origin: http://localhost:5173` | 200, `Access-Control-Allow-Origin` echoes that origin |
| GW-02 | Correlation id minted at the edge | GET /api/payments/{id} with a forged `X-Correlation-Id` header | Response's `X-Correlation-Id` is **different** from the forged one |
| GW-03 | Rate limiting on the payments route | 25 rapid POSTs to /api/payments from one client | At least one request receives `429 Too Many Requests` |
| GW-04 | Unrouted path | GET /api/does-not-exist | 404 |

## Notifications

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| NOTIF-01 | Notification recorded after a successful payment | GET /api/notifications/{customerId} after PAY-01 | 200, includes a `PaymentSucceeded` entry |
| NOTIF-02 | Notification recorded after a decline | GET /api/notifications/{customerId} after PAY-04 | 200, includes a `PaymentFailed` entry |

## MCP server (unit-tested, not E2E — see why below)

| ID | Scenario | Test | Expected result |
|---|---|---|---|
| MCP-01 | Refuses a refund on a non-test-mode payment | `PayflowMcpToolsTest.refusesRefundWhenPaymentIsNotTestMode` | Tool returns a refusal string; `refundClient` never called |
| MCP-02 | Refuses a refund on a non-refundable payment | `PayflowMcpToolsTest.refusesRefundWhenPaymentIsNotSucceeded` | Tool returns a refusal string; `refundClient` never called |
| MCP-03 | Issues a refund on a valid sandbox payment | `PayflowMcpToolsTest.issuesRefundWhenPaymentIsSandboxAndSucceeded` | Tool calls `refundClient` with a deterministic Idempotency-Key |

MCP tools speak the MCP protocol (SSE/JSON-RPC via Spring AI's MCP server), not plain REST — the
guardrail logic itself is pure Java with REST clients mocked out, so a JUnit test exercises the
exact same code path a real MCP tool call would, without needing a full MCP client in the test
suite. Covered in `mcp-server/src/test/java/com/payflow/mcp/PayflowMcpToolsTest.java`.

## MCP tool-call audit trail

Every tool call — success or guardrail refusal — is written to `mcp_tool_invocations`
(`McpAuditRepository`), making "the complete history of everything an AI agent has ever done
through this system" a queryable fact rather than a claim. The write side is unit-tested
alongside the guardrails above (`PayflowMcpToolsTest.refusesRefundWhenPaymentIsNotTestMode` etc.
each assert the matching `McpAuditRepository.record(...)` call, and
`stillReturnsAResultWhenTheAuditWriteItselfFails` proves a database hiccup here can never break a
tool call); the read side is a plain REST endpoint, so it's E2E-tested like any other.

| ID | Scenario | Steps | Expected result |
|---|---|---|---|
| MCP-AUDIT-01 | Audit log is reachable | `GET /api/mcp/invocations` | 200 |

## Unit tests (already covered elsewhere, listed for completeness)

Run via `./mvnw test`. See each test class for the specific scenarios:
- `PaymentServiceTest` — idempotency replay, success, card-declined mapping
- `LedgerPostingServiceTest` — balanced entries, redelivery no-op, refund reversal, ledger-rejection/compensation trigger
- `RefundServiceTest` — success, amount-exceeds-remaining rejection, gateway denial
- `NotificationServiceTest` — dedupe by event id
- `AssistantServiceTest` — hallucination guard, cited sources, live-failure-code query enrichment
- `PayflowMcpToolsTest` — see MCP-01..03 above
- `EdgeCorrelationIdFilterTest` — a forged correlation id is never forwarded
