# Runbook: gateway_timeout

## Symptom
The platform did not receive a response from the payment gateway within the configured timeout.
Unlike card_declined or insufficient_funds, this is NOT the cardholder's bank saying no — it's an
infrastructure-level failure to get an answer at all.

## Why this is handled differently in PayFlow
payment-initiation-service's circuit breaker (see ResilientStripeGateway) deliberately does NOT
ignore this exception the way it ignores CardDeclinedException: repeated gateway_timeout failures
count toward opening the circuit breaker, because a timeout is evidence the gateway itself may be
unhealthy, not evidence about any particular cardholder.

## Common causes
- The payment gateway (or our network path to it) is experiencing a genuine outage or elevated
  latency.
- A transient network partition between our service and the gateway's region.
- The gateway is healthy but our own configured timeout is too aggressive for a legitimately slow
  (but otherwise successful) request — worth checking gateway-side status pages before assuming
  the worst.

## Resolution
1. Check whether the circuit breaker for the gateway is currently OPEN (see the
   resilience4j.circuitbreaker metrics on /actuator/metrics or the Grafana dashboard). If it's
   open, new requests are already failing fast instead of piling up — that's working as intended.
2. Do NOT manually retry a timed-out charge blindly: because we never got a definitive answer
   from the gateway, the charge may have actually succeeded on the gateway's side even though we
   never saw the response. Reconcile first (query the gateway directly for this idempotency key)
   before deciding whether to retry or consider it failed.
3. Once the gateway's own status page confirms recovery, the circuit breaker will automatically
   transition to half-open and allow a small number of trial requests through.

## When to escalate
Escalate immediately (not after a threshold) — a timeout means the business is losing legitimate
revenue to an infrastructure problem outside customers' control, unlike card-level declines.
