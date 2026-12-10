# 4. Idempotency keys and a single approval per action

Status: accepted

## Context
Sensitive actions (replacement orders, refund reviews, coupons) must run at most once, after a manager approves. Agents and the console may retry requests, and two managers may click approve at the same moment.

## Decision
- Every action request carries an `idempotency_key`; recommended actions use `ticket_id:tool_name`, so any number of drafts suggesting the same action create it once.
- The key is unique in the database and stored with a SHA-256 of the canonical payload. A retry with the same payload returns the original action (`200`, `Idempotent-Replay: true`); the same key with a different payload is `409 idempotency_conflict`.
- A race between identical requests is resolved by the unique constraint; the loser receives the winner's action.
- Approvals are unique per action and the action row has an optimistic lock, so only one decision wins. The executor refuses to run a sensitive action that is not approved.

## Alternatives considered
- Client-generated keys only: correct but easy to misuse from the console.
- Distributed locks: more moving parts than unique constraints.

## Consequences
Tested with eight concurrent identical requests (one row) and double approval (`409`). Real downstream calls would move to a transactional outbox (see PRODUCTION_READINESS.md).
