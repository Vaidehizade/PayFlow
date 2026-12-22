# Runbook: card_declined

## Symptom
The payment gateway returned a decline on an otherwise well-formed charge request. The card
itself is valid (it passed basic format/Luhn checks) but the issuing bank refused the charge.

## Common causes
- The issuing bank's own fraud model flagged the transaction (most common cause).
- The card has expired or was reported lost/stolen since it was last used.
- The merchant category code or transaction pattern looks unusual for this cardholder (e.g. a
  sudden large purchase, or a purchase from an unusual country).
- The customer's bank has a hard cap on certain transaction types (some debit cards block
  "card-not-present" online purchases by default).

## Resolution
1. Do NOT immediately retry the same card with the same amount — issuing banks often extend a
   short decline window after a refusal, and an immediate retry can look like card testing fraud
   and make the next decline more likely, not less.
2. Ask the customer to contact their card issuer to authorize this merchant/transaction, or to
   try a different card.
3. If this is a recurring/subscription charge, offer a grace period and retry with exponential
   backoff over a few days (banks often clear a temporary block within 24-72 hours).
4. If the same card declines across multiple unrelated customers in a short window, treat it as a
   possible stolen-card-testing pattern rather than six independent unlucky declines.

## When to escalate
Escalate to the payments team if the decline rate for card_declined crosses 5% of total attempts
in an hour — that's a signal of either a gateway-side issue or a fraud attack, not normal
cardholder-level declines.
