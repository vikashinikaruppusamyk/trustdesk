# 3. Safe fallback instead of failure

Status: accepted

## Context
Model calls can time out, hit rate limits, return invalid JSON, or produce a reply that breaks a guardrail. Support agents still need an answer.

## Decision
Every failure path produces a deterministic, policy-cited reply from `SafeReplyComposer` and escalates the ticket. The same composer powers the mock model, so key-free demos and tests behave like a careful agent. The trace records why the fallback ran, including the rejected model reply. The daily budget guard reuses this path: when the budget is spent, model calls stop and fallbacks run.

## Alternatives considered
- Return an error: the agent is blocked and retries add load during an outage.
- Retry until success: unbounded latency and cost.

## Consequences
The API never fails because of the model. The fallback rate becomes a key health metric (`trustdesk_agent_runs_total{status="completed_with_fallback"}`) with an alert.
