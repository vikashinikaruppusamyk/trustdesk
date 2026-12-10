# 1. The model proposes, code decides

Status: accepted

## Context
TrustDesk recommends actions such as replacements, refund reviews, coupons and account locks. Ticket text is written by customers and may contain prompt injection. A model that follows an injected instruction must not be able to trigger an unsafe action.

## Decision
The model only produces proposals: a category, a draft and recommended tools. Code then decides:
- `PolicyFactsService` computes the facts (windows from `created_at`, final sale, warranty, safety, guardrail flags).
- `TriageService` applies engine rules after the model (safety means urgent and escalate; flags mean escalate).
- `ActionPolicy` re-checks every recommended tool; `ToolActionService` re-checks again on request and enforces approval.
- `OutputGuard` rejects unsafe replies and substitutes a safe template.

## Alternatives considered
- Trust the model with tool calling directly: simplest, but one successful injection executes an action.
- A second model as a checker: adds cost and latency, and can be fooled the same way.

## Consequences
Safety does not depend on model quality: `CompromisedModelIT` uses a model that obeys the injection and the engine still contains it. The cost is that new policy rules are code changes, reviewed and tested like any other change.
