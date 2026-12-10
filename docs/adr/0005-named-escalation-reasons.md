# 5. Escalation from a named reason, not a yes/no

Status: accepted (after the first real-model eval)

## Context
With a yes/no `should_escalate`, `gpt-4o-mini` escalated routine tickets (a delivery delay, a duplicate charge, a final-sale refund) "to be safe". Escalation accuracy was 62.5%, and explicit instructions in the prompt only partly helped. Over-escalation is safe but sends routine work to specialists.

## Decision
The triage model names an `escalation_reason` from a fixed list: `safety`, `identity_verification`, `manipulation`, `uncovered`, or `none`. Escalation follows from the reason. Urgency and frustration are priority signals, never reasons. Any other value is a schema failure and triggers the fallback. Engine rules still add escalation for safety, guardrail flags and account changes, whatever the model says.

## Alternatives considered
- More prompt wording: tried first (prompt v2); it fixed one case of three.
- An engine rule that removes escalation for some categories: would let code lower safety, which the design avoids. Code may only add escalation.

## Consequences
Escalation accuracy rose to 100% on the eval set, and each escalation carries an auditable reason in the trace. The reason list is a product decision that support leads can review.
