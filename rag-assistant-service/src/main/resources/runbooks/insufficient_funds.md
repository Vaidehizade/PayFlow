# Runbook: insufficient_funds

## Symptom
The charge was declined specifically because the cardholder's account did not have enough
available balance or credit to cover the amount at the time of the attempt.

## Common causes
- Debit card linked to a checking account with low available balance.
- Credit card is near or at its credit limit.
- A hold from a prior pending transaction (e.g. a hotel or gas station pre-auth) is temporarily
  reducing the available balance even though the statement balance looks fine.

## Resolution
1. This is a genuine customer-side funding issue, not a system fault — do not treat it as a
   gateway or platform error in dashboards or alerting.
2. For one-off purchases: ask the customer to use a different payment method or try again once
   funds are available.
3. For subscriptions: implement smart retry timing — funds often become available around payday
   or at the start of the month, so retrying 3-5 days later has a meaningfully higher success
   rate than retrying the next day.
4. Never retry more than a few times in quick succession — repeated insufficient_funds attempts
   can trigger additional bank-side fees for the customer (NSF fees), which creates goodwill
   problems even though it's not our platform's fault.

## When to escalate
Escalate only if insufficient_funds suddenly spikes platform-wide (not just for one merchant or
customer segment) — that can indicate the gateway is mis-reporting a different decline reason as
insufficient_funds, which is itself a gateway integration bug worth investigating.
