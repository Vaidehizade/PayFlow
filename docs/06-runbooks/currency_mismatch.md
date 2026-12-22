# Runbook: currency_mismatch

## Symptom
The charge was declined because the currency requested for the transaction isn't one the card
(or the merchant account) supports for this type of charge.

## Common causes
- A card issued in a currency the card network doesn't allow for cross-border charges without
  dynamic currency conversion enabled.
- A merchant account configured for settlement in a currency the card's network doesn't route to
  from the cardholder's region.
- A client-side bug sending the wrong ISO 4217 currency code for the customer's selected country.

## Resolution
1. Check whether the amount/currency pair reaching payment-initiation-service matches what the
   frontend displayed to the customer — a currency_mismatch is often a client bug, not a gateway
   or bank issue.
2. If the customer's card genuinely can't support the merchant's settlement currency, the fix is
   commercial (offer an alternative payment method), not a retry — retrying with the same
   currency will fail identically every time.
3. Unlike gateway_timeout, this is a deterministic failure: retrying without changing the
   currency or payment method will never succeed, so this should never be queued for automatic
   retry logic.

## When to escalate
Escalate if currency_mismatch appears for a currency that previously worked fine — that suggests
a merchant account configuration change or a card network routing change, not a one-off customer
issue.
