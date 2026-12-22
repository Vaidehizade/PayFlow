# Runbook: fraud_suspected

## Symptom
The gateway (or our own risk checks) flagged this payment as potentially fraudulent rather than
rejecting it for a mundane reason like insufficient funds. This is the most sensitive failure
category — both false positives (blocking a legitimate customer) and false negatives (letting
fraud through) carry real cost.

## Common causes
- Velocity: many payment attempts in a short window from the same card, IP, or device
  fingerprint.
- Mismatch between billing address / IP geolocation and the card's issuing country.
- The card number matches a pattern seen in a recent breach or card-testing campaign elsewhere on
  the platform.

## Resolution
1. Never auto-retry a fraud_suspected decline — unlike card_declined or gateway_timeout, retrying
   can look like exactly the velocity pattern that triggered the flag in the first place, making
   things worse.
2. If the customer disputes the flag, route to manual review rather than overriding
   automatically; manual review should check the velocity/geo signals above before clearing it.
3. refund_sandbox_payment and other MCP tools in this project are deliberately scoped to
   sandbox/test-mode transactions only for exactly this class of reason — an AI agent should
   never be able to independently clear a fraud flag or move real money without a human in the
   loop.

## When to escalate
Always escalate fraud_suspected patterns that repeat against the same merchant or customer
segment within 24 hours — isolated flags are normal background noise, repeated ones usually
indicate an active attack in progress.
