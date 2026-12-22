# Local Setup & Demo Script

## Prerequisites

- Docker + Docker Compose
- JDK 21 (only needed if you want to run `./mvnw` outside Docker)
- Node 20 (only needed to run the frontend outside Docker)
- Nothing else is required by default — the platform runs in **simulated** Stripe mode and uses a
  local embedding model, so no Stripe account and no Anthropic API key are needed just to bring
  the whole stack up.

## 1. Bring everything up

```bash
cd infra
docker compose up --build
```

This builds and starts: Postgres (with pgvector), Kafka (KRaft, single broker), Redis, Tempo,
Prometheus, Grafana, all 7 Spring Boot services, and the frontend.

First build takes a while (each Java service builds its own Maven reactor inside Docker — the
`--mount=type=cache,target=/root/.m2` in each Dockerfile means the dependency download only
really happens once across rebuilds). `rag-assistant-service` additionally downloads the
`all-MiniLM-L6-v2` ONNX embedding model on its first request/startup — that also needs internet
access once, then it's cached.

Services, once up:

| Service | Port |
|---|---|
| Frontend | http://localhost:5173 |
| API Gateway | http://localhost:8080 |
| payment-initiation-service | http://localhost:8081 |
| ledger-service | http://localhost:8082 |
| refund-service | http://localhost:8083 |
| notification-service | http://localhost:8084 |
| rag-assistant-service | http://localhost:8085 |
| mcp-server | http://localhost:8086 |
| fraud-service | http://localhost:8087 |
| Grafana | http://localhost:3000 (anonymous admin access) |
| Prometheus | http://localhost:9090 |

## 2. To use the real Stripe test-mode API

```bash
export STRIPE_MODE=live
export STRIPE_SECRET_KEY=sk_test_...   # must start with sk_test_ — enforced in code
docker compose up --build
```

The RAG assistant generates answers with a free, local Ollama model (`llama3.2:3b`, pulled
automatically on first startup) — no API key needed there at all. `STRIPE_MODE=live` is the only
optional real-credential path left in this sandbox.

## 3. Demo script (what to show, in order)

**a) Log in first — every route below needs it**

The gateway requires a JWT on every route except login itself (see `docs/02-architecture.md`'s
security section). Grab a token once and reuse it:

```bash
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"demo","password":"demo123"}' | jq -r .token)
```

**b) Idempotent payment creation**

```bash
IDEMKEY=$(uuidgen)
curl -s -X POST http://localhost:8080/api/payments \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $IDEMKEY" -H "Content-Type: application/json" \
  -d '{"customerId":"cust_demo","amountMinor":2500,"currency":"usd","paymentMethodToken":"pm_card_visa"}' | jq

# Replay the exact same request — same Idempotency-Key, same body:
curl -s -X POST http://localhost:8080/api/payments \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $IDEMKEY" -H "Content-Type: application/json" \
  -d '{"customerId":"cust_demo","amountMinor":2500,"currency":"usd","paymentMethodToken":"pm_card_visa"}' | jq
```
Point out: identical response both times, same `id`, and the gateway was only ever called once
(visible in the service logs — only one "Simulated Stripe charge" line).

**c) A failure, and the circuit breaker**

```bash
curl -s -X POST http://localhost:8080/api/payments \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" -H "Content-Type: application/json" \
  -d '{"customerId":"cust_demo","amountMinor":500,"currency":"usd","paymentMethodToken":"pm_card_declined"}' | jq
```
Then fire several `pm_card_timeout` requests in a row and watch the circuit breaker open in the
logs / Grafana (`resilience4j_circuitbreaker_state`).

**d) Fraud check**

```bash
# Over the amount threshold — blocked before the Stripe gateway is ever called:
curl -s -X POST http://localhost:8080/api/payments \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" -H "Content-Type: application/json" \
  -d '{"customerId":"cust_demo_fraud","amountMinor":600000,"currency":"usd","paymentMethodToken":"pm_card_visa"}' | jq

curl -s "http://localhost:8080/api/fraud/checks" -H "Authorization: Bearer $TOKEN" | jq
```

**e) A refund and the ledger**

```bash
PAYMENT_ID=<id from step b>
curl -s -X POST http://localhost:8080/api/refunds \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" -H "Content-Type: application/json" \
  -d "{\"paymentId\":\"$PAYMENT_ID\",\"amountMinor\":2500,\"reason\":\"customer_request\"}" | jq

curl -s "http://localhost:8080/api/ledger/accounts/CASH/balance" -H "Authorization: Bearer $TOKEN" | jq
curl -s "http://localhost:8080/api/ledger/accounts/MERCHANT_RECEIVABLE:cust_demo/balance" -H "Authorization: Bearer $TOKEN" | jq
```

**f) Ask the assistant (streamed, with memory)**

```bash
curl -s -X POST http://localhost:8080/api/assistant/ask \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"question":"why did my payment get declined?"}' | jq
```
Then repeat with a real `transactionId` from a `pm_card_declined` payment, and point out the
response includes the transaction's live `failureCode` and cites the runbook file by name. In the
dashboard (not curl), show the same question streaming token-by-token, a follow-up question in
the same conversation that doesn't need to restate context, and the thumbs up/down feedback.

**g) Webhooks**

```bash
curl -s -X POST http://localhost:8080/api/webhooks/subscriptions \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"url":"https://webhook.site/<your-id>"}' | jq
```
Create another payment and show the signed delivery arrive at that URL, then
`GET /api/webhooks/deliveries` for the audit trail.

**h) Live activity feed**

Open the dashboard's "Live activity" tab, then create a payment from curl in a second terminal —
point out it appears on the already-open tab instantly, proving it's genuinely push-based (SSE),
not the tab polling itself.

**i) MCP tools from Claude Desktop**

Add to Claude Desktop's MCP config (`claude_desktop_config.json`):

```json
{
  "mcpServers": {
    "payflow": {
      "url": "http://localhost:8086/sse"
    }
  }
}
```

Then ask Claude Desktop: "List any failed payments from the last day on PayFlow, pick one, and
tell me what went wrong." Watch it call `list_failed_payments`, then
`get_transaction_status`/`ask_payment_assistant`. Try asking it to refund a payment that ISN'T a
sandbox payment (there isn't one in this system — point out verbally that
`refund_sandbox_payment` would refuse even if there were, and why).

**j) Observability**

Open Grafana (http://localhost:3000) → PayFlow Overview dashboard → show request rate, p95
latency, and the circuit breaker panel reacting to the `pm_card_timeout` burst from step (c).
Open Tempo (via Grafana's Explore) and find one trace that spans the gateway → service →
database to show the correlation id tying it together.

## 4. Running tests

```bash
./mvnw test                 # every Java module (unit tests)
cd frontend && npm install && npm run build

cd infra && ./e2e-tests.sh  # end-to-end, against the already-running stack — see docs/08-test-plan.md
```

The E2E suite covers 46 test cases (JWT auth, idempotency, every decline path, the circuit
breaker, the fraud check, ledger balance correctness, the refund saga, the RAG hallucination
guard and chat memory, CORS, rate limiting, correlation-id spoofing, notifications, the live SSE
feed, and webhooks) and prints a PASS/FAIL/SKIP line per case — each ID matches a row in
[`docs/08-test-plan.md`](08-test-plan.md), which also documents the few MCP-guardrail cases that
are unit-tested rather than E2E-tested (MCP speaks the MCP protocol, not plain REST, so the
guardrail logic is exercised directly in `PayflowMcpToolsTest` instead).

## 5. Kubernetes (optional)

```bash
kind create cluster
# build and load every image into kind, e.g.:
for svc in payment-initiation-service ledger-service refund-service notification-service rag-assistant-service mcp-server api-gateway; do
  docker build -f "$svc/Dockerfile" -t "payflow/$svc:latest" .
  kind load docker-image "payflow/$svc:latest"
done

cp infra/k8s/base/secrets.example.yaml infra/k8s/base/secrets.yaml
kubectl apply -f infra/k8s/base/secrets.yaml
kubectl apply -k infra/k8s/base
kubectl -n payflow get pods
```
