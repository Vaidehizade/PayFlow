# Runbook: duplicate_payment

## Symptom
The gateway or our own checks detected that a payment with the same amount, card, and merchant
was processed moments earlier, and declined this one as a likely accidental duplicate (e.g. a
customer double-clicking "Pay" on a slow page).

## How this relates to idempotency in PayFlow
This is a different problem from the Idempotency-Key mechanism in payment-initiation-service.
The Idempotency-Key protects against the SAME logical request being retried (same key, e.g. a
client-side network retry) — it returns the original cached result rather than charging twice.
duplicate_payment, by contrast, is the gateway (or a heuristic) catching what LOOKS like a second
distinct request that the client didn't mark as a retry, but that is suspiciously identical to a
recent one — e.g. the client generated a *new* Idempotency-Key for what was really the same
user intent (a page refresh, a double click before the UI disabled the button).

## Resolution
1. Check the client application's "submit" button / form handling — this failure almost always
   means the client-side idempotency key isn't being held stable across a double-submit, not a
   backend bug.
2. Do not treat this as a hard failure needing a refund process — nothing was actually charged.
3. If customers report being charged twice despite seeing this decline, that is a genuine
   reconciliation issue and should bypass this runbook entirely — escalate immediately.

## When to escalate
Escalate if duplicate_payment rate rises sharply after a frontend deploy — it's one of the
fastest signals that a release broke double-submit protection on the checkout page.
