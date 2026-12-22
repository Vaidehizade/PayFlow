# Problem Statement

## The problem

Every payments system fails some fraction of the time — declined cards, timed-out gateways,
duplicate submissions, fraud flags. That's normal. What's usually broken is everything
*around* the failure:

1. **The failure is opaque.** A support engineer sees "payment failed, code=card_declined" and
   has to go dig through runbooks (if they're even centralized), Slack history, or tribal
   knowledge to figure out what that actually means and what to do about it.
2. **Investigating a failure means touching production data by hand.** Someone runs an ad-hoc
   SQL query or clicks through an internal admin tool to find the transaction, then another tool
   to check the gateway's dashboard, then maybe a third to issue a refund — all manually, all
   slow, all a little risky.
3. **"Just add an AI chatbot" usually makes this worse, not better.** A generic LLM wrapper that
   can "answer questions about payments" either hallucinates a plausible-sounding but wrong
   explanation, or it's given broad, unscoped access to production systems so it can actually do
   something — which is its own incident waiting to happen.
4. **Correctness under concurrency and partial failure is treated as an afterthought.** Retried
   requests double-charging a card, a crash between "charge the card" and "record the charge,"
   a refund succeeding at the gateway but never being reflected in internal books — these are the
   actual hard problems in payments engineering, and a lot of portfolio projects skip straight
   past them to the CRUD and the UI.

## What this project is

PayFlow is a sandbox payments platform (Stripe test mode / simulated gateway, fake data only)
built to take all four of those seriously at once:

- A **payments core** (initiation, ledger, refunds, notifications) built on the actual patterns
  production payment systems use for correctness: idempotency keys, a transactional outbox,
  event-driven consistency, a choreographed saga with real compensation logic, and
  retry/circuit-breaker policies that distinguish a business decline from an infrastructure
  fault.
- An **AI assistant** that answers "why did this payment fail?" by combining a live lookup of the
  actual transaction with semantic search over real failure runbooks — and refuses to answer,
  rather than guessing, when it doesn't have enough grounding.
- An **MCP server** that gives any MCP-compatible AI client (Claude Desktop, etc.) a narrow,
  guarded window into the system: it can look up and list transactions, ask the assistant, and
  issue a refund — but only against a payment it has independently verified is in sandbox/test
  mode.

## Who this is for

This project exists to demonstrate the combination of three things an interviewer usually only
sees separately: production-grade Java/Spring backend engineering, event-driven distributed
systems design, and applied AI (RAG + MCP) built with the same rigor as the rest of the system —
not bolted on as a demo gimmick.
