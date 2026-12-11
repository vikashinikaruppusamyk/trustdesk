# Production readiness

What TrustDesk already does to run safely, and what a production rollout would add. Items marked **in place** are implemented and tested in this repository; **next** items are the planned work, in priority order.

## 1. Summary

| Area | In place | Next |
| --- | --- | --- |
| Correctness | 53 automated tests: unit, PostgreSQL integration (Testcontainers), a compromised-model test, 8-way concurrency test; eval suite on a real model | Larger eval set, eval regression gate on prompt changes |
| AI safety | Input injection scan, document quarantine, output guard, code-enforced action policy, approval gate, safe fallbacks | Semantic injection classifier alongside the rules |
| Reliability | Timeouts, retries with backoff, fallback on any model failure, idempotent actions, optimistic locking | Transactional outbox for tool execution |
| Cost control | Per-call cost and tokens in traces and metrics; daily spend and call caps; per-user rate limit | Shared budget store for multiple instances; per-team budgets |
| Observability | Request IDs in logs, headers and errors; Prometheus metrics; health endpoint; full AI traces | Dashboards and alerts (below), OpenTelemetry tracing |
| Security | Bearer auth with roles, constant-time token check, stateless API, non-root container, secrets only from the environment, PII masked before model calls | SSO/OIDC, secrets manager, audit log export |
| Delivery | CI: build, all tests, Docker build and smoke test on every push and PR; Flyway migrations | Image scanning, staged deploys, migration review |
| API | OpenAPI description and Swagger UI; one error shape with codes | Versioned API (`/api/v1`), published client |

## 2. Reliability

**Model calls.** Every call has a 5 s connect and 60 s read timeout. Rate limits (429), server errors and empty answers are retried twice with backoff; other errors fail fast. Any failure, schema violation or guardrail hit produces a safe, policy-cited reply and escalates the ticket, so support work never stops because the provider is down. The trace records the reason.

**Tool actions.** Each action has a unique idempotency key and a payload hash. Retries return the original action (`Idempotent-Replay: true`); the same key with a different payload is a `409`. Concurrent identical requests resolve to one row (unique constraint; tested with 8 parallel requests). Approval is one row per action plus an optimistic lock, so two managers cannot execute the same action twice.

**Next: transactional outbox.** Today an approved action executes inside the approval transaction against a mock executor. With real downstream systems (orders, payments), the approval would write an outbox row in the same transaction, and a worker would execute it with the idempotency key, retrying until the downstream confirms. That removes the gap where a crash after the external call but before commit could lose the result.

**Database.** Flyway owns the schema (`V1`, `V2`); Hibernate never changes it. Production would run migrations as a separate deploy step, take backups with point-in-time recovery, and review each migration for locking on large tables.

## 3. Cost control

| Control | Default | Setting |
| --- | --- | --- |
| Per-user limit on AI endpoints (triage, drafts, evals) | 20 per minute | `AI_RATE_LIMIT_PER_MINUTE` |
| Daily spend cap (provider-reported cost) | 0.50 USD | `AI_DAILY_BUDGET_USD` |
| Daily model call cap | 1000 | `AI_DAILY_CALL_LIMIT` |

When a cap is reached, model calls stop and the safe fallback runs, so tickets are still triaged and escalated without further spend. Measured cost with `openai/gpt-4o-mini`: about 0.00015 USD per triage and a full 8-case eval run (with judge) under 0.005 USD.

**Next.** Counters are per instance and reset on restart. With more than one instance they move to PostgreSQL or Redis, and budgets become per team. The rate limit would also be enforced at the API gateway.

## 4. Observability

**Logs.** Every request gets an `X-Request-Id` (the caller's, if well formed). It appears in every log line of that request, in the response header, and in error bodies as `request_id`, so a user's report maps straight to the logs. For JSON logs, set `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.

**Metrics** at `/actuator/prometheus` (MANAGER token):

| Metric | Tags | Use |
| --- | --- | --- |
| `trustdesk_ai_requests_seconds` | task, provider, model, outcome | Latency percentiles and error rate per task |
| `trustdesk_ai_tokens_total` | task, type (prompt/completion), model | Token usage trends |
| `trustdesk_ai_cost_usd_total` | task, model | Spend per task and model |
| `trustdesk_agent_runs_total` | run_type, status | Fallback rate (`completed_with_fallback`) |
| `trustdesk_actions_requested_total` | tool, status | Action volume by tool |
| `trustdesk_actions_decisions_total` | tool, decision, status | Approval and rejection rates, failed executions |
| `trustdesk_actions_idempotent_replays_total` | tool | Client retry behaviour |

**Traces.** Each triage and draft run stores retrieved document IDs, tool decisions, guardrail results, the model's raw proposal (including rejected replies), prompt version, model, latency, tokens and cost. This is the audit trail for "why did the AI say that".

**Alerts to set up**

| Alert | Condition | Why |
| --- | --- | --- |
| Model errors | error outcome above 10% for 10 min | Provider outage or bad key; users get fallbacks |
| Fallback rate | `completed_with_fallback` above 20% of runs for 30 min | Model quality or guardrail regression |
| Spend | daily cost above 80% of budget | Budget will cut in soon |
| Guardrail spike | escalations with input flags 3x baseline | Possible attack campaign |
| Failed actions | any `failed` action | Downstream system problem, needs a human |
| Latency | p95 triage above 10 s | User-facing slowness |

## 5. Security

**In place**
- Every `/api/**` call needs a bearer token; tokens are compared in constant time. Managers approve actions, ingest documents, run evals and read metrics; agents cannot.
- Stateless API without cookies, so CSRF does not apply. Unknown routes return 404; anything not listed is denied.
- Secrets come only from the environment; `.env` is git-ignored. The container runs as a non-root user.
- Customer contact details are masked before text reaches the model or a trace.
- Ticket text and documents are treated as data: tagged in prompts, scanned for injection, and never able to widen what the action policy allows.

**Threat model (main risks)**

| Threat | Mitigation | Residual risk |
| --- | --- | --- |
| Prompt injection in a ticket | Input scan, data tags, engine overrides, action policy, output guard | Novel paraphrases can pass the scan; actions and replies are still bounded |
| Poisoned knowledge document | Provenance and directive checks quarantine it; quarantined docs never reach prompts | An internal author writing harmful policy; needs document review |
| Prompt or secret leak | Canary in system prompt, secret patterns in output guard, nothing secret in prompts | Low |
| Unauthorised action | Role check, approval gate, executor refuses unapproved sensitive actions | Compromised manager token; needs SSO and MFA |
| Duplicate execution | Idempotency key, unique constraints, optimistic lock | None known |
| Cost abuse | Rate limit, daily caps | Per-instance counters until shared |
| Token theft | Tokens from environment, HTTPS at the edge | Static demo tokens; replace with OIDC |

**Next.** Replace demo tokens with OIDC (Spring Security resource server, roles from the identity provider). Keep secrets in a secrets manager. Export approvals and traces to an append-only audit store. Put the service behind TLS with security headers. Restrict CORS to the console origin. Disable Swagger UI in production (`SPRINGDOC_SWAGGER_UI_ENABLED=false`).

## 6. Data and privacy

Traces keep masked ticket text and model output for audit. Production would set a retention period (for example 90 days for traces, longer for approvals), encrypt the database at rest, and provide deletion by customer ID. Model calls go to a third-party provider; a data-processing agreement and region choice are required before real customer data is sent.

## 7. Deployment and scaling

The app is a stateless container plus PostgreSQL. Scale horizontally behind a load balancer once budget and rate-limit counters are shared. Use `/actuator/health` for liveness and readiness probes. Run evals in CI against the mock on every change, and against the real model before releasing a prompt change. Prompts carry versions (`triage-v3`, `draft-v2`) stored on every trace, so a quality change can be traced to a release.

## 8. Runbook

| Symptom | Check | Action |
| --- | --- | --- |
| All drafts are templates | `trustdesk_agent_runs_total{status="completed_with_fallback"}`, app logs for `AI provider` | Check provider status and key; check daily budget; raise or wait for reset |
| 429 for users | `rate_limited` errors in logs by user | Normal for scripts; raise `AI_RATE_LIMIT_PER_MINUTE` if real usage |
| Action stuck in `approval_required` | Actions tab | Needs a manager decision |
| Action `failed` | Action result and request ID in logs | Fix downstream, then request again with a new idempotency key |
| Eval stuck in `running` | Restart marks it failed | Start a new run |
