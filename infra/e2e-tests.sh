#!/usr/bin/env bash
# End-to-end test suite for the live PayFlow stack. Implements every test case in
# docs/08-test-plan.md — the ID printed next to each result matches a row in that table.
#
# Prerequisite: the stack is already up (`docker compose up -d` from this directory).
# Usage: ./e2e-tests.sh
set -uo pipefail

GATEWAY="http://localhost:8080/api"
# Every customerId that gets charged more than once below is suffixed with this per-run id.
# fraud-service's velocity counter lives in Redis with a 60s TTL, keyed by customerId — without
# this, two runs of this script started less than 60s apart would share that counter and the
# second run's early charges could get spuriously fraud_blocked by the FIRST run's leftover
# count, long before this run's own velocity test ever gets to exercise that path on purpose.
RUN_ID=$(uuidgen | cut -c1-8)
PASS=0
FAIL=0
SKIP=0

pass() { PASS=$((PASS+1)); printf "  \033[32mPASS\033[0m  %-8s %s\n" "$1" "$2"; }
fail() { FAIL=$((FAIL+1)); printf "  \033[31mFAIL\033[0m  %-8s %s\n" "$1" "$2"; }
skip() { SKIP=$((SKIP+1)); printf "  \033[33mSKIP\033[0m  %-8s %s\n" "$1" "$2"; }

# IMPORTANT: always use printf '%s', never `echo "$var"`, to pass JSON through to jq. bash's
# builtin `echo` interprets literal "\n" escape sequences inside the string as real newline
# bytes in this environment, which turns validly-escaped JSON (a markdown file's content, with
# its real newlines escaped as \n) into invalid JSON once it round-trips through a variable —
# jq then fails with "control characters ... must be escaped". printf '%s' does not do this.
jf() { # jf <json-string> <jq-filter>
  printf '%s' "$1" | jq -r "$2" 2>/dev/null
}
jexpr() { # jexpr <json-string> <jq-args...>  — forwards everything after the json to jq, so
          # `jexpr "$x" --arg id "$y" 'filter'` works (not just a single bare filter arg).
  local json=$1; shift
  printf '%s' "$json" | jq -e "$@" >/dev/null 2>&1
}

section() { printf "\n\033[1m%s\033[0m\n" "$1"; }

new_key() { uuidgen; }

create_payment() { # create_payment <idemKey> <amount> <token> [customerId]
  curl -s -X POST "$GATEWAY/payments" \
    -H "Idempotency-Key: $1" -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" \
    -d "{\"customerId\":\"${4:-cust_e2e_$RUN_ID}\",\"amountMinor\":$2,\"currency\":\"usd\",\"paymentMethodToken\":\"$3\"}"
}

# Transparent curl wrapper: every call below targeting $GATEWAY gets the bearer token attached
# automatically, so none of the existing test bodies below had to be rewritten call-by-call —
# only this one function changes. A call that doesn't target $GATEWAY (e.g. hitting a backend
# service's actuator endpoint directly) passes through unauthenticated, exactly as before.
gw_curl() {
  local has_gateway=false arg
  for arg in "$@"; do
    case "$arg" in *"$GATEWAY"*) has_gateway=true ;; esac
  done
  if [ "$has_gateway" = true ]; then
    command curl -H "Authorization: Bearer $TOKEN" "$@"
  else
    command curl "$@"
  fi
}

###############################################################################
section "Authentication (AUTH-xx)"
###############################################################################

RESP_AUTH01=$(curl -s -X POST "$GATEWAY/auth/login" -H "Content-Type: application/json" \
  -d '{"username":"demo","password":"demo123"}')
TOKEN=$(jf "$RESP_AUTH01" '.token')
if [ -n "$TOKEN" ] && [ "$TOKEN" != "null" ]; then
  pass "AUTH-01" "login with correct demo credentials returns a token"
else
  fail "AUTH-01" "expected a token, got: $RESP_AUTH01"
  echo "Cannot continue without a token — aborting." >&2
  exit 1
fi

CODE_AUTH02=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY/auth/login" -H "Content-Type: application/json" \
  -d '{"username":"demo","password":"wrong-password"}')
if [ "$CODE_AUTH02" = "401" ]; then
  pass "AUTH-02" "login with a wrong password -> 401"
else
  fail "AUTH-02" "expected 401, got $CODE_AUTH02"
fi

CODE_AUTH03=$(curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/payments/$(uuidgen)")
if [ "$CODE_AUTH03" = "401" ]; then
  pass "AUTH-03" "a protected route with no Authorization header -> 401"
else
  fail "AUTH-03" "expected 401, got $CODE_AUTH03"
fi

CODE_AUTH04=$(curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/payments/$(uuidgen)" -H "Authorization: Bearer not-a-real-token")
if [ "$CODE_AUTH04" = "401" ]; then
  pass "AUTH-04" "a protected route with a garbage token -> 401"
else
  fail "AUTH-04" "expected 401, got $CODE_AUTH04"
fi

CODE_AUTH05=$(curl -s -o /dev/null -w "%{http_code}" -X OPTIONS "$GATEWAY/payments" \
  -H "Origin: http://localhost:5173" -H "Access-Control-Request-Method: POST")
if [ "$CODE_AUTH05" = "200" ]; then
  pass "AUTH-05" "CORS preflight (OPTIONS) is never gated behind a token"
else
  fail "AUTH-05" "expected 200, got $CODE_AUTH05"
fi

# Regression check: POST /api/auth/login is NOT a gateway route (AuthController answers it
# directly), so a CORS policy scoped only to gateway routes (spring.cloud.gateway.globalcors)
# would never apply here — a real browser's preflight for it would get Spring WebFlux's default
# "no CORS config for this handler" 403, silently breaking the login page in any browser despite
# curl-without-Origin and every other AUTH-xx check above passing fine. See CorsConfig.
CODE_AUTH06=$(curl -s -o /dev/null -w "%{http_code}" -X OPTIONS "$GATEWAY/auth/login" \
  -H "Origin: http://localhost:5173" -H "Access-Control-Request-Method: POST" -H "Access-Control-Request-Headers: content-type")
if [ "$CODE_AUTH06" = "200" ]; then
  pass "AUTH-06" "CORS preflight for the login route itself (not a gateway route) also succeeds"
else
  fail "AUTH-06" "expected 200, got $CODE_AUTH06"
fi

###############################################################################
section "Payment initiation (PAY-xx)"
###############################################################################

KEY01=$(new_key)
RESP_PAY01=$(create_payment "$KEY01" 2500 pm_card_visa cust_e2e_$RUN_ID)
PAY01_ID=$(jf "$RESP_PAY01" '.id')
PAY01_STATUS=$(jf "$RESP_PAY01" '.status')
PAY01_CREATED=$(jf "$RESP_PAY01" '.createdAt')
if [ "$PAY01_STATUS" = "SUCCEEDED" ] && [ -n "$PAY01_ID" ] && [ "$PAY01_ID" != "null" ]; then
  pass "PAY-01" "create payment succeeds (id=$PAY01_ID)"
else
  fail "PAY-01" "expected SUCCEEDED, got: $RESP_PAY01"
fi

RESP_PAY02=$(create_payment "$KEY01" 2500 pm_card_visa cust_e2e_$RUN_ID)
PAY02_ID=$(jf "$RESP_PAY02" '.id')
PAY02_CREATED=$(jf "$RESP_PAY02" '.createdAt')
if [ "$PAY02_ID" = "$PAY01_ID" ] && [ "$PAY02_CREATED" = "$PAY01_CREATED" ]; then
  pass "PAY-02" "idempotent replay returned the identical cached response"
else
  fail "PAY-02" "replay returned a different response: $RESP_PAY02"
fi

RESP_PAY03=$(gw_curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY/payments" \
  -H "Idempotency-Key: $KEY01" -H "Content-Type: application/json" \
  -d '{"customerId":"cust_e2e","amountMinor":9999,"currency":"usd","paymentMethodToken":"pm_card_visa"}')
if [ "$RESP_PAY03" = "409" ]; then
  pass "PAY-03" "reusing Idempotency-Key with a different body -> 409"
else
  fail "PAY-03" "expected 409, got $RESP_PAY03"
fi

# Plain indexed arrays (not associative) — this script targets bash 3.2, macOS's default,
# which has no declare -A support.
DECLINE_TOKENS=(pm_card_declined pm_card_insufficientfunds pm_card_fraud pm_card_currencymismatch pm_card_duplicate)
DECLINE_CODES=(card_declined insufficient_funds fraud_suspected currency_mismatch duplicate_payment)
DECLINE_TEST_IDS=(PAY-04 PAY-05 PAY-06 PAY-07 PAY-08)
DECLINE_IDS=()
idx=0
while [ $idx -lt ${#DECLINE_TOKENS[@]} ]; do
  token=${DECLINE_TOKENS[$idx]}
  expected=${DECLINE_CODES[$idx]}
  tid=${DECLINE_TEST_IDS[$idx]}
  # A dedicated customerId, not cust_e2e: 5 charges in this loop plus PAY-01's would otherwise
  # trip fraud-service's own velocity limit (>5 charges/60s for one customer) on the 5th of these,
  # turning a "card declined" assertion into a "fraud_blocked" one for reasons unrelated to what
  # this loop is actually testing.
  resp=$(create_payment "$(new_key)" 500 "$token" cust_e2e_declines_$RUN_ID)
  status=$(jf "$resp" '.status'); code=$(jf "$resp" '.failureCode'); id=$(jf "$resp" '.id')
  DECLINE_IDS[$idx]=$id
  if [ "$status" = "FAILED" ] && [ "$code" = "$expected" ]; then
    pass "$tid" "$token -> FAILED/$code"
  else
    fail "$tid" "$token expected FAILED/$expected, got: $resp"
  fi
  idx=$((idx+1))
done
PAY04_ID=${DECLINE_IDS[0]}
PAY05_ID=${DECLINE_IDS[1]}

RESP_PAY09=$(gw_curl -s "$GATEWAY/payments/$PAY01_ID")
if [ "$(jf "$RESP_PAY09" '.id')" = "$PAY01_ID" ]; then
  pass "PAY-09" "get payment by id"
else
  fail "PAY-09" "unexpected response: $RESP_PAY09"
fi

CODE_PAY10=$(gw_curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/payments/$(uuidgen)")
if [ "$CODE_PAY10" = "404" ]; then
  pass "PAY-10" "get payment by unknown id -> 404"
else
  fail "PAY-10" "expected 404, got $CODE_PAY10"
fi

RESP_PAY11=$(gw_curl -s "$GATEWAY/payments?status=FAILED&sinceDuration=PT24H&limit=50")
if jexpr "$RESP_PAY11" --arg id "$PAY04_ID" 'map(.id) | index($id) != null'; then
  pass "PAY-11" "list failed payments includes PAY-04's id"
else
  fail "PAY-11" "PAY-04 id not found in failed list: $RESP_PAY11"
fi

CODE_PAY12=$(gw_curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY/payments" \
  -H "Idempotency-Key: $(new_key)" -H "Content-Type: application/json" \
  -d '{"amountMinor":500,"currency":"usd","paymentMethodToken":"pm_card_visa"}')
if [ "$CODE_PAY12" = "400" ]; then
  pass "PAY-12" "missing customerId -> 400"
else
  fail "PAY-12" "expected 400, got $CODE_PAY12"
fi

# PAY-13 deliberately trips the stripeGateway circuit breaker, which then fails fast on every
# subsequent charge attempt — including legitimate ones — for its configured
# wait-duration-in-open-state (10s). It runs LAST, after every other test that needs a healthy
# gateway, specifically so it doesn't poison them. See its definition near the end of this file.

###############################################################################
section "Fraud check (FRAUD-xx)"
###############################################################################

RESP_FRAUD01=$(create_payment "$(new_key)" 600000 pm_card_visa cust_fraud_amount)
if [ "$(jf "$RESP_FRAUD01" '.status')" = "FAILED" ] && [ "$(jf "$RESP_FRAUD01" '.failureCode')" = "fraud_blocked" ]; then
  pass "FRAUD-01" "charge over the amount threshold is blocked before the gateway is ever called"
else
  fail "FRAUD-01" "expected FAILED/fraud_blocked, got: $RESP_FRAUD01"
fi

echo "  running FRAUD-02 (6 rapid charges for one customer, expecting the 6th+ to be velocity-blocked)..."
FRAUD02_OK=true
for i in 1 2 3 4 5; do
  RESP=$(create_payment "$(new_key)" 500 pm_card_visa cust_fraud_velocity_$RUN_ID)
  [ "$(jf "$RESP" '.status')" = "SUCCEEDED" ] || FRAUD02_OK=false
done
RESP_FRAUD02_OVER=$(create_payment "$(new_key)" 500 pm_card_visa cust_fraud_velocity_$RUN_ID)
if [ "$FRAUD02_OK" = "true" ] && [ "$(jf "$RESP_FRAUD02_OVER" '.failureCode')" = "fraud_blocked" ]; then
  pass "FRAUD-02" "6th charge within the velocity window is blocked"
else
  fail "FRAUD-02" "expected first 5 to succeed and the 6th to be fraud_blocked, last response: $RESP_FRAUD02_OVER"
fi

RESP_FRAUD_CHECKS=$(gw_curl -s "$GATEWAY/fraud/checks")
if jexpr "$RESP_FRAUD_CHECKS" 'any(.[]; .decision == "BLOCK")'; then
  pass "FRAUD-03" "fraud check audit log shows at least one BLOCK decision"
else
  fail "FRAUD-03" "expected a BLOCK row in the audit log, got: $RESP_FRAUD_CHECKS"
fi

###############################################################################
section "Ledger (LED-xx)"
###############################################################################

sleep 2 # let the outbox publish + ledger consume before reading balances
RESP_CASH_BEFORE=$(gw_curl -s "$GATEWAY/ledger/accounts/CASH/balance")
CASH_BEFORE=$(jf "$RESP_CASH_BEFORE" '.balanceMinor')
RESP_RECV_BEFORE=$(gw_curl -s "$GATEWAY/ledger/accounts/MERCHANT_RECEIVABLE:cust_ledger_test_$RUN_ID/balance")
RECV_BEFORE=$(jf "$RESP_RECV_BEFORE" '.balanceMinor')

KEY_LED=$(new_key)
RESP_LED=$(create_payment "$KEY_LED" 4000 pm_card_visa cust_ledger_test_$RUN_ID)
LED_PAYMENT_ID=$(jf "$RESP_LED" '.id')
sleep 2

RESP_CASH_AFTER=$(gw_curl -s "$GATEWAY/ledger/accounts/CASH/balance")
CASH_AFTER=$(jf "$RESP_CASH_AFTER" '.balanceMinor')
RESP_RECV_AFTER=$(gw_curl -s "$GATEWAY/ledger/accounts/MERCHANT_RECEIVABLE:cust_ledger_test_$RUN_ID/balance")
RECV_AFTER=$(jf "$RESP_RECV_AFTER" '.balanceMinor')

CASH_DELTA=$((CASH_AFTER - CASH_BEFORE))
RECV_DELTA=$((RECV_AFTER - RECV_BEFORE))
if [ "$CASH_DELTA" = "-4000" ] && [ "$RECV_DELTA" = "4000" ]; then
  pass "LED-01" "balanced entries: CASH delta=$CASH_DELTA, receivable delta=$RECV_DELTA (net zero)"
else
  fail "LED-01" "unbalanced: CASH delta=$CASH_DELTA, receivable delta=$RECV_DELTA"
fi

RESP_LED02=$(gw_curl -s "$GATEWAY/ledger/accounts/NOT_A_REAL_ACCOUNT/balance")
if [ "$(jf "$RESP_LED02" '.balanceMinor')" = "0" ]; then
  pass "LED-02" "unknown account balance is 0, not an error"
else
  fail "LED-02" "unexpected response: $RESP_LED02"
fi

RESP_LED03=$(gw_curl -s "$GATEWAY/ledger/transactions/$LED_PAYMENT_ID")
ENTRY_COUNT=$(printf '%s' "$RESP_LED03" | jq 'length' 2>/dev/null)
if [ "$ENTRY_COUNT" = "2" ]; then
  pass "LED-03" "2 ledger entries recorded for the payment"
else
  fail "LED-03" "expected 2 entries, got: $RESP_LED03"
fi

###############################################################################
section "Refunds (REF-xx)"
###############################################################################

KEY_REF=$(new_key)
RESP_REF01=$(gw_curl -s -X POST "$GATEWAY/refunds" \
  -H "Idempotency-Key: $KEY_REF" -H "Content-Type: application/json" \
  -d "{\"paymentId\":\"$PAY01_ID\",\"amountMinor\":2500,\"reason\":\"customer_request\"}")
REF01_ID=$(jf "$RESP_REF01" '.id')
REF01_STATUS=$(jf "$RESP_REF01" '.status')
if [ "$REF01_STATUS" = "SUCCEEDED" ] && [ -n "$REF01_ID" ] && [ "$REF01_ID" != "null" ]; then
  pass "REF-01" "refund of PAY-01 succeeds (id=$REF01_ID)"
else
  fail "REF-01" "expected SUCCEEDED, got: $RESP_REF01"
fi

RESP_REF02=$(gw_curl -s -X POST "$GATEWAY/refunds" \
  -H "Idempotency-Key: $KEY_REF" -H "Content-Type: application/json" \
  -d "{\"paymentId\":\"$PAY01_ID\",\"amountMinor\":2500,\"reason\":\"customer_request\"}")
if [ "$(jf "$RESP_REF02" '.id')" = "$REF01_ID" ]; then
  pass "REF-02" "idempotent replay returned the identical refund"
else
  fail "REF-02" "replay returned a different response: $RESP_REF02"
fi

CODE_REF03=$(gw_curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY/refunds" \
  -H "Idempotency-Key: $(new_key)" -H "Content-Type: application/json" \
  -d "{\"paymentId\":\"$PAY01_ID\",\"amountMinor\":1,\"reason\":\"customer_request\"}")
if [ "$CODE_REF03" = "422" ]; then
  pass "REF-03" "refunding an already-fully-refunded payment -> 422"
else
  fail "REF-03" "expected 422, got $CODE_REF03"
fi

CODE_REF04=$(gw_curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY/refunds" \
  -H "Idempotency-Key: $(new_key)" -H "Content-Type: application/json" \
  -d "{\"paymentId\":\"$PAY04_ID\",\"amountMinor\":500,\"reason\":\"customer_request\"}")
if [ "$CODE_REF04" = "422" ]; then
  pass "REF-04" "refunding a non-SUCCEEDED payment -> 422"
else
  fail "REF-04" "expected 422, got $CODE_REF04"
fi

sleep 2
RESP_RECV_AFTER_REFUND=$(gw_curl -s "$GATEWAY/ledger/accounts/MERCHANT_RECEIVABLE:cust_e2e_$RUN_ID/balance")
RECV_AFTER_REFUND=$(jf "$RESP_RECV_AFTER_REFUND" '.balanceMinor')
if [ -n "$RECV_AFTER_REFUND" ]; then
  pass "REF-05" "post-refund receivable balance for cust_e2e_$RUN_ID is now $RECV_AFTER_REFUND"
else
  fail "REF-05" "could not read post-refund balance: $RESP_RECV_AFTER_REFUND"
fi

RESP_REF06=$(gw_curl -s "$GATEWAY/refunds/$REF01_ID")
if [ "$(jf "$RESP_REF06" '.id')" = "$REF01_ID" ]; then
  pass "REF-06" "get refund by id"
else
  fail "REF-06" "unexpected response: $RESP_REF06"
fi

###############################################################################
section "RAG assistant (RAG-xx)"
###############################################################################

RESP_RAG01=$(gw_curl -s -X POST "$GATEWAY/assistant/ask" -H "Content-Type: application/json" \
  -d '{"question":"what is the capital of France?"}')
if [ "$(jf "$RESP_RAG01" '.grounded')" = "false" ]; then
  pass "RAG-01" "off-topic question is refused instead of guessed"
else
  fail "RAG-01" "expected grounded=false, got: $RESP_RAG01"
fi

RESP_RAG02=$(gw_curl -s "$GATEWAY/assistant/runbooks/card_declined")
CONTENT_RAG02=$(jf "$RESP_RAG02" '.content')
if printf '%s' "$CONTENT_RAG02" | grep -qi "card_declined"; then
  pass "RAG-02" "exact runbook lookup for card_declined"
else
  fail "RAG-02" "unexpected response: $RESP_RAG02"
fi

CODE_RAG03=$(gw_curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/assistant/runbooks/not_a_real_code")
if [ "$CODE_RAG03" = "404" ]; then
  pass "RAG-03" "unknown failure code -> 404"
else
  fail "RAG-03" "expected 404, got $CODE_RAG03"
fi

# RAG-04/05 call the real LLM (Ollama by default — no API key required at all since the swap
# away from Anthropic, so these always run now, not just when a key happens to be configured).
# They're the slowest checks in the suite (CPU-only inference on a multi-paragraph prompt), which
# is expected and fine — see docs/02-architecture.md for why that trade-off was made deliberately.
echo "  running RAG-04/RAG-05 (real LLM calls — slower, CPU-only local inference)..."
RESP_RAG04=$(gw_curl -s --max-time 120 -X POST "$GATEWAY/assistant/ask" -H "Content-Type: application/json" \
  -d '{"question":"why was my card declined?"}')
if [ "$(jf "$RESP_RAG04" '.grounded')" = "true" ] && jexpr "$RESP_RAG04" '.sources | index("card_declined.md")'; then
  pass "RAG-04" "grounded answer cites card_declined.md"
else
  fail "RAG-04" "unexpected response: $RESP_RAG04"
fi

RESP_RAG05=$(gw_curl -s --max-time 120 -X POST "$GATEWAY/assistant/ask" -H "Content-Type: application/json" \
  -d "{\"question\":\"why did payment $PAY05_ID fail?\",\"transactionId\":\"$PAY05_ID\"}")
if [ "$(jf "$RESP_RAG05" '.liveTransactionFailureCode')" = "insufficient_funds" ]; then
  pass "RAG-05" "live transaction lookup resolved insufficient_funds for PAY-05"
else
  fail "RAG-05" "unexpected response: $RESP_RAG05"
fi

echo "  running RAG-06 (chat memory: two /ask calls sharing a conversationId both persist to SPRING_AI_CHAT_MEMORY)..."
CONV_ID=$(new_key)
gw_curl -s --max-time 120 -X POST "$GATEWAY/assistant/ask" -H "Content-Type: application/json" \
  -d "{\"question\":\"why was my card declined?\",\"conversationId\":\"$CONV_ID\"}" >/dev/null
gw_curl -s --max-time 120 -X POST "$GATEWAY/assistant/ask" -H "Content-Type: application/json" \
  -d "{\"question\":\"why was my card declined, one more time?\",\"conversationId\":\"$CONV_ID\"}" >/dev/null
MEMORY_ROWS=$(docker exec payflow-postgres-1 psql -U payflow -d payflow_rag -t -c \
  "SELECT count(*) FROM spring_ai_chat_memory WHERE conversation_id='$CONV_ID'" 2>/dev/null | tr -d '[:space:]')
if [ -n "$MEMORY_ROWS" ] && [ "$MEMORY_ROWS" -ge 4 ] 2>/dev/null; then
  pass "RAG-06" "chat memory accumulated $MEMORY_ROWS messages across 2 calls sharing a conversationId"
else
  fail "RAG-06" "expected >= 4 memory rows (2 user + 2 assistant turns), got '$MEMORY_ROWS'"
fi

echo "  running FB-01 (submit feedback referencing a real questionId)..."
RESP_FB_ASK=$(gw_curl -s --max-time 120 -X POST "$GATEWAY/assistant/ask" -H "Content-Type: application/json" \
  -d '{"question":"why was my card declined?"}')
FB_QUESTION_ID=$(jf "$RESP_FB_ASK" '.questionId')
CODE_FB=$(gw_curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY/assistant/feedback" -H "Content-Type: application/json" \
  -d "{\"questionId\":\"$FB_QUESTION_ID\",\"question\":\"why was my card declined?\",\"helpful\":true}")
if [ "$CODE_FB" = "200" ] && [ -n "$FB_QUESTION_ID" ] && [ "$FB_QUESTION_ID" != "null" ]; then
  pass "FB-01" "feedback accepted for questionId=$FB_QUESTION_ID"
else
  fail "FB-01" "expected 200 with a real questionId, got code=$CODE_FB questionId='$FB_QUESTION_ID'"
fi

CODE_UFC=$(gw_curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/assistant/unmatched-failure-codes")
if [ "$CODE_UFC" = "200" ]; then
  pass "UFC-01" "unmatched-failure-codes report endpoint is reachable"
else
  fail "UFC-01" "expected 200, got $CODE_UFC"
fi

# MCP speaks the MCP protocol (SSE + JSON-RPC), not plain REST, so the audit-logging logic
# itself is unit-tested in PayflowMcpToolsTest (same reasoning as the guardrail tests above it) —
# this just confirms the audit trail's REST read side is reachable.
CODE_MCP=$(gw_curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/mcp/invocations")
if [ "$CODE_MCP" = "200" ]; then
  pass "MCP-AUDIT-01" "tool-invocation audit log endpoint is reachable"
else
  fail "MCP-AUDIT-01" "expected 200, got $CODE_MCP"
fi

###############################################################################
section "API Gateway (GW-xx)"
###############################################################################

CORS_HEADERS=$(gw_curl -s -i -X OPTIONS "$GATEWAY/payments" \
  -H "Origin: http://localhost:5173" \
  -H "Access-Control-Request-Method: POST" \
  -H "Access-Control-Request-Headers: content-type")
if printf '%s' "$CORS_HEADERS" | grep -i "Access-Control-Allow-Origin" | grep -q "localhost:5173"; then
  pass "GW-01" "CORS preflight echoes the dashboard's origin"
else
  fail "GW-01" "no matching CORS header found in: $CORS_HEADERS"
fi

FORGED_ID="attacker-supplied-id-00000000"
RESP_GW02=$(gw_curl -s -i "$GATEWAY/payments/$PAY01_ID" -H "X-Correlation-Id: $FORGED_ID")
RETURNED_ID=$(printf '%s' "$RESP_GW02" | grep -i "^X-Correlation-Id:" | head -1 | cut -d' ' -f2 | tr -d '\r')
if [ -n "$RETURNED_ID" ] && [ "$RETURNED_ID" != "$FORGED_ID" ]; then
  pass "GW-02" "a client-forged correlation id is never forwarded (got a fresh $RETURNED_ID)"
else
  fail "GW-02" "forged correlation id was reflected back: $RETURNED_ID"
fi

echo "  running GW-03 (25 parallel requests against the rate-limited payments route)..."
TMP429=$(mktemp)
# Idempotency-Keys and bodies precomputed BEFORE the timed loop, and curl backgrounded directly
# (no subshell wrapper, no gw_curl's own per-call string matching) — under system load, every
# bit of per-iteration overhead here is time for Redis's token bucket to refill, which can mask
# the burst this test exists to trigger even though the limiter is working correctly.
GW03_KEYS=()
for n in $(seq 1 25); do GW03_KEYS[$n]=$(new_key); done
for n in $(seq 1 25); do
  curl -s -o /dev/null -w "%{http_code}\n" -X POST "$GATEWAY/payments" \
    -H "Idempotency-Key: ${GW03_KEYS[$n]}" -H "Content-Type: application/json" -H "Authorization: Bearer $TOKEN" \
    -d "{\"customerId\":\"cust_ratelimit_${RUN_ID}_$n\",\"amountMinor\":100,\"currency\":\"usd\",\"paymentMethodToken\":\"pm_card_visa\"}" \
    >> "$TMP429" &
done
wait
if grep -q "^429$" "$TMP429"; then
  pass "GW-03" "rate limiter returned 429 under burst load"
else
  fail "GW-03" "no 429 seen across 25 parallel requests — results: $(sort "$TMP429" | uniq -c | tr '\n' ' ')"
fi
rm -f "$TMP429"

CODE_GW04=$(gw_curl -s -o /dev/null -w "%{http_code}" "$GATEWAY/does-not-exist")
if [ "$CODE_GW04" = "404" ]; then
  pass "GW-04" "unrouted path -> 404"
else
  fail "GW-04" "expected 404, got $CODE_GW04"
fi

###############################################################################
section "Notifications (NOTIF-xx)"
###############################################################################

# A charge for this exact customerId that actually fails, so NOTIF-02 below observes a
# PaymentFailed notification this run genuinely caused — not a row left over from some earlier
# run of this script reusing the same literal customerId (notification-service never deletes
# old rows, so a fixed/reused id would let this pass by coincidence on stale history alone).
create_payment "$(new_key)" 500 pm_card_declined cust_e2e_$RUN_ID >/dev/null

sleep 2
RESP_NOTIF01=$(gw_curl -s "$GATEWAY/notifications/cust_e2e_$RUN_ID")
if jexpr "$RESP_NOTIF01" 'map(.eventType) | index("PaymentSucceeded")'; then
  pass "NOTIF-01" "PaymentSucceeded notification recorded for cust_e2e_$RUN_ID"
else
  fail "NOTIF-01" "no PaymentSucceeded notification found: $RESP_NOTIF01"
fi

if jexpr "$RESP_NOTIF01" 'map(.eventType) | index("PaymentFailed")'; then
  pass "NOTIF-02" "PaymentFailed notification recorded for cust_e2e_$RUN_ID"
else
  fail "NOTIF-02" "no PaymentFailed notification found: $RESP_NOTIF01"
fi

###############################################################################
section "Real-time (RT-xx)"
###############################################################################

echo "  running RT-01 (subscribe to SSE, create a payment from a separate request, confirm live push)..."
TMP_SSE=$(mktemp)
# `timeout` execs its argument as a real binary, not a shell function — gw_curl (a bash
# function) isn't visible to that lookup, so the auth header goes on a plain `curl` call here.
( timeout 8 curl -sN -H "Authorization: Bearer $TOKEN" "$GATEWAY/notifications/stream" > "$TMP_SSE" 2>&1 ) &
SSE_PID=$!
sleep 1
create_payment "$(new_key)" 750 pm_card_visa cust_rt_test >/dev/null
wait $SSE_PID
if grep -q "event:notification" "$TMP_SSE" && grep -q "cust_rt_test\|succeeded" "$TMP_SSE"; then
  pass "RT-01" "payment created in a separate request arrived on the live SSE stream"
else
  fail "RT-01" "expected a notification event on the stream, got: $(cat "$TMP_SSE")"
fi
rm -f "$TMP_SSE"

echo "  running RT-02 (streaming assistant endpoint — real LLM, slower)..."
RT02_OUT=$(gw_curl -sN --max-time 120 -X POST "$GATEWAY/assistant/ask/stream" -H "Content-Type: application/json" \
  -d '{"question":"why was my card declined?"}')
META_LINE=$(printf '%s\n' "$RT02_OUT" | grep '"type":"meta"' | head -1 | sed 's/^data://')
TOKEN_COUNT=$(printf '%s\n' "$RT02_OUT" | grep -c '"type":"token"')
if jexpr "$META_LINE" '.grounded == true' && [ "$TOKEN_COUNT" -gt 1 ]; then
  pass "RT-02" "streamed a meta event plus $TOKEN_COUNT token chunks"
else
  fail "RT-02" "expected a grounded meta event followed by multiple token chunks, got $TOKEN_COUNT token(s)"
fi

###############################################################################
section "Webhooks (WH-xx)"
###############################################################################

echo "  running WH-01/02/03 (register subscription, trigger delivery, verify HMAC signature)..."
WH_RECEIVER_LOG=$(mktemp)
python3 - "$WH_RECEIVER_LOG" > /dev/null 2>&1 <<'PYEOF' &
import http.server, sys
log_path = sys.argv[1]
class Handler(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        length = int(self.headers.get('Content-Length', 0))
        body = self.rfile.read(length)
        sig = self.headers.get('X-PayFlow-Signature', '')
        with open(log_path, 'a') as f:
            f.write(f"{sig}|{body.decode()}\n")
        self.send_response(200)
        self.end_headers()
    def log_message(self, format, *args):
        pass
http.server.HTTPServer(('0.0.0.0', 9796), Handler).serve_forever()
PYEOF
WH_RECEIVER_PID=$!
sleep 1

WH_SUB=$(gw_curl -s -X POST "$GATEWAY/webhooks/subscriptions" -H "Content-Type: application/json" \
  -d '{"url":"http://host.docker.internal:9796/hook"}')
WH_SUB_ID=$(jf "$WH_SUB" '.id')
WH_SECRET=$(jf "$WH_SUB" '.secret')

if [ -n "$WH_SUB_ID" ] && [ "$WH_SUB_ID" != "null" ] && [[ "$WH_SECRET" == whsec_* ]]; then
  pass "WH-01" "subscription created, secret returned once (id=$WH_SUB_ID)"
else
  fail "WH-01" "expected id + whsec_ secret, got: $WH_SUB"
fi

create_payment "$(new_key)" 999 pm_card_visa cust_wh_test >/dev/null
sleep 2
kill "$WH_RECEIVER_PID" 2>/dev/null
wait "$WH_RECEIVER_PID" 2>/dev/null

WH_DELIVERED_LINE=$(grep "cust_wh_test" "$WH_RECEIVER_LOG" | tail -1)
WH_SIG=${WH_DELIVERED_LINE%%|*}
WH_BODY=${WH_DELIVERED_LINE#*|}
if [ -n "$WH_BODY" ] && [ -n "$WH_SECRET" ]; then
  # Some openssl builds (e.g. LibreSSL on macOS) print just the bare hex digest with no
  # "(stdin)= " label prefix at all, unlike GNU/Linux builds — strip a prefix if present,
  # leave the line alone (already bare hex) if not, so this works on both.
  WH_EXPECTED_SIG=$(printf '%s' "$WH_BODY" | openssl dgst -sha256 -hmac "$WH_SECRET" | sed 's/^.*= *//')
else
  WH_EXPECTED_SIG=""
fi
if [ -n "$WH_BODY" ]; then
  pass "WH-02" "webhook delivery received for the triggering payment event"
else
  fail "WH-02" "no delivery reached the subscribed endpoint within the wait window"
fi
if [ -n "$WH_SIG" ] && [ "$WH_SIG" = "$WH_EXPECTED_SIG" ]; then
  pass "WH-03" "HMAC-SHA256 signature verifies against the subscription secret"
else
  fail "WH-03" "signature mismatch: got=$WH_SIG expected=$WH_EXPECTED_SIG"
fi

RESP_WH_DELIVERIES=$(gw_curl -s "$GATEWAY/webhooks/deliveries")
if jexpr "$RESP_WH_DELIVERIES" --arg sub "$WH_SUB_ID" 'any(.[]; .subscriptionId == $sub and .status == "SUCCEEDED")'; then
  pass "WH-04" "delivery log shows a SUCCEEDED row for this subscription"
else
  fail "WH-04" "expected a SUCCEEDED delivery row for subscription $WH_SUB_ID, got: $RESP_WH_DELIVERIES"
fi

CODE_WH_UNSUB=$(gw_curl -s -o /dev/null -w "%{http_code}" -X DELETE "$GATEWAY/webhooks/subscriptions/$WH_SUB_ID")
if [ "$CODE_WH_UNSUB" = "204" ]; then
  pass "WH-05" "unsubscribe returns 204"
else
  fail "WH-05" "expected 204, got $CODE_WH_UNSUB"
fi
rm -f "$WH_RECEIVER_LOG"

###############################################################################
section "Circuit breaker (PAY-13) — runs last, deliberately breaks the gateway for ~10s"
###############################################################################

echo "  running PAY-13 (6x pm_card_timeout, checking circuit breaker opens)..."
# Dedicated customerId, not cust_e2e: fraud-service's velocity check runs BEFORE the Stripe
# gateway call, so 6 calls for a customer that's already near its velocity limit would get
# fraud_blocked and never even reach the gateway — the breaker would never open, and this test
# would stop exercising what it's named for.
for n in 1 2 3 4 5 6; do
  create_payment "$(new_key)" 500 pm_card_timeout cust_e2e_breaker_$RUN_ID >/dev/null
done
sleep 1
RESP_CB=$(gw_curl -s "http://localhost:8081/actuator/metrics/resilience4j.circuitbreaker.state?tag=name:stripeGateway&tag=state:open")
CB_STATE=$(jf "$RESP_CB" '.measurements[0].value // empty')
if [ "$CB_STATE" = "1" ] || [ "$CB_STATE" = "1.0" ]; then
  pass "PAY-13" "circuit breaker for stripeGateway is OPEN after repeated timeouts"
else
  fail "PAY-13" "expected breaker state open=1, got '$CB_STATE' (may need a bit more load/time)"
fi
echo "  (waiting ~11s for the breaker's wait-duration-in-open-state to elapse so it doesn't affect anything run after this script)"
sleep 11

###############################################################################
section "Summary"
###############################################################################
echo "  Passed:  $PASS"
echo "  Failed:  $FAIL"
echo "  Skipped: $SKIP"
echo
if [ "$FAIL" -eq 0 ]; then
  printf "\033[32mAll checks passed.\033[0m\n"
  exit 0
else
  printf "\033[31m%s check(s) failed.\033[0m\n" "$FAIL"
  exit 1
fi
