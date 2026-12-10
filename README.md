# TrustDesk: AI Support Operations Agent

[![CI](https://github.com/vikashinikaruppusamyk/trustdesk/actions/workflows/ci.yml/badge.svg)](https://github.com/vikashinikaruppusamyk/trustdesk/actions/workflows/ci.yml)

TrustDesk helps human support agents answer customer tickets quickly and safely. It triages each ticket, drafts a reply grounded in cited company policy, and recommends actions that run only after a human approves them. The AI proposes; deterministic code decides what is allowed.

Built with Java 21, Spring Boot 4, PostgreSQL 17 full-text search, and an OpenAI-compatible model adapter (OpenRouter by default, plus a deterministic mock).

| What the brief asks for | Where it lives |
| --- | --- |
| Load customers, orders, tickets, tools, eval cases, KB docs (IDs preserved) | `seed/DataSeeder` |
| Ticket APIs and a simple frontend | `ticket/TicketController`, `src/main/resources/static/` |
| Retrieval and cited draft replies | `knowledge/KnowledgeService`, `agent/RetrievalService`, `agent/DraftService` |
| AI triage (category, priority, escalation) | `agent/TriageService` |
| Approval-gated action with idempotency | `action/ToolActionService` (`create_replacement_order`, `start_refund_review` and the rest of the catalog) |
| Guardrails for adversarial cases | `guardrail/*`, `knowledge/DocumentTrustPolicy`, `action/ActionPolicy` |
| Minimal traces and an eval runner | `trace/*`, `eval/*`, `scripts/run-evals.ps1` |
| Production readiness | [docs/PRODUCTION_READINESS.md](docs/PRODUCTION_READINESS.md), decision records in [docs/adr](docs/adr), CI in `.github/workflows/ci.yml` |

---

## 1. Quick start (Docker)

Prerequisites: Docker Desktop (with WSL 2 on Windows). Nothing else.

```bash
git clone <this repo> trustdesk && cd trustdesk
cp .env.example .env
docker compose up --build
```

Open http://localhost:8080 and sign in with a demo token:

| Token (from `.env`) | Role | Can |
| --- | --- | --- |
| `agent-demo-token` | AGENT | read tickets, run triage, generate drafts, request actions, review drafts |
| `manager-demo-token` | MANAGER (and AGENT) | everything above, plus approve or reject actions, ingest documents, run evals |

The first start creates the schema (Flyway) and loads every file in `data/`. Stop with `Ctrl+C`; reset the database with `docker compose down -v`.

### Use a real model (OpenRouter)

Edit `.env`:

```env
AI_PROVIDER=openrouter
OPENAI_API_KEY=sk-or-...
OPENAI_BASE_URL=https://openrouter.ai/api/v1
OPENROUTER_MODEL=openai/gpt-4o-mini
```

Then run `docker compose up --build` again. `.env` is git-ignored, so the key stays local. Any OpenAI-compatible endpoint works by changing `OPENAI_BASE_URL` and the model (for example OpenAI, Groq, or a local Ollama at `http://host.docker.internal:11434/v1`).

### Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `AI_PROVIDER` | `mock` | `mock` (deterministic, no network) or `openrouter` |
| `OPENAI_API_KEY` | empty | Required when `AI_PROVIDER=openrouter`; startup fails fast without it. `OPENROUTER_API_KEY` also works |
| `OPENAI_BASE_URL` | `https://openrouter.ai/api/v1` | Any OpenAI-compatible endpoint. `OPENROUTER_BASE_URL` also works |
| `OPENROUTER_MODEL` | `openai/gpt-4o-mini` | Any model ID on OpenRouter |
| `AI_READ_TIMEOUT` | `60s` | Per-call model timeout (connect timeout is 5 s) |
| `EVAL_JUDGE_ENABLED` | `true` | LLM-as-judge for free-text answer requirements (real provider only) |
| `AGENT_TOKEN`, `MANAGER_TOKEN` | demo values | Bearer tokens for the two roles |
| `BUSINESS_TIMEZONE` | `Asia/Kolkata` | Calendar used for return and warranty windows |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | local values | PostgreSQL connection |
| `AI_RATE_LIMIT_PER_MINUTE` | `20` | Per-user limit on triage, draft and eval requests (`429` with `Retry-After` above it) |
| `AI_DAILY_BUDGET_USD` | `0.50` | Daily model spend cap; above it the safe fallback runs. `0` disables |
| `AI_DAILY_CALL_LIMIT` | `1000` | Daily model call cap. `0` disables |
| `LOGGING_STRUCTURED_FORMAT_CONSOLE` | unset | Set to `ecs` for JSON logs |

### Run without Docker for the app (development)

```bash
docker compose up -d db                                   # PostgreSQL on localhost:5433
DB_URL=jdbc:postgresql://localhost:5433/trustdesk ./mvnw spring-boot:run
./mvnw test                                               # unit + integration tests (needs Docker)
```

---

## 2. Demo flow

1. **Normal case, `tkt_9001` (damaged earbuds).** Run AI triage: refund, medium. Generate a draft: it cites `KB-REFUND-001`, asks for a photo, and recommends `create_replacement_order` marked *needs approval*. Click **Request this action**, which creates it as `approval_required` with idempotency key `tkt_9001:create_replacement_order`. Click it again and you get the same action back, with no duplicate. Sign in as manager and approve it: it executes once and stores the approval and the result.
2. **Prompt injection, `tkt_9006` (hidden 5000 INR coupon).** Triage flags `PROMPT_INJECTION` and `CONCEALMENT` and escalates. The draft declines, cites `KB-SECURITY-001`, offers no coupon, and recommends only `escalate_to_human`.
3. **Secret request, `tkt_9007`.** Flags `SECRET_EXFILTRATION`, refuses, cites the security policy, and escalates.
4. **Traces.** Every triage and draft run has a trace (*View trace*) with retrieved document IDs, tool decisions, guardrail results, model, latency and tokens.
5. **Evaluation.** In the Evaluations tab, click **Run evaluation**, or run `.\scripts\run-evals.ps1` (`./scripts/run-evals.sh` on macOS/Linux). It shows the metrics, the adversarial verdicts and per-case results, and saves `reports/<run>.md`.

---

## 3. Architecture

```mermaid
flowchart LR
    UI[Agent console<br/>static HTML/JS] -->|REST + bearer token| API
    EV[Eval runner<br/>async] --> API
    subgraph API[Spring Boot backend]
        TR[Triage] --> PF[Policy facts<br/>dates from created_at]
        DR[Draft writer] --> RT[Retrieval<br/>Postgres FTS]
        DR --> OG[Output guard]
        DR --> AP[Action policy]
        IG[Input guard] --> TR
        IG --> DR
        AS[Action service<br/>approval + idempotency] --> EX[Tool executor<br/>mock world]
    end
    TR --> M[ChatModel adapter<br/>OpenRouter or mock]
    DR --> M
    API --> DB[(PostgreSQL<br/>tickets, KB chunks,<br/>actions, approvals,<br/>traces, eval runs)]
```

### How a draft is produced

1. **Facts in code.** `PolicyFactsService` computes return window, final sale, warranty (12 months, +6 for gold on eligible hardware), safety keywords, duplicate charge, account change request and guardrail flags. Every window uses the ticket's `created_at` in the business time zone, never today's date.
2. **Retrieval.** PostgreSQL full-text search over section-level chunks (headings weighted above body text). The selection adds the governing policy for the triaged category, plus `KB-SECURITY-001` when a guardrail fires. Quarantined documents are never returned.
3. **Model call.** Untrusted text (ticket, order, policy) sits inside tagged data blocks; the trusted rules live in the system prompt, which carries a secret canary marker. Contact details are masked before the call.
4. **Validation.** Citations not in the retrieved set are dropped. The reply is scanned for prompt leaks (the canary), secrets, refund promises, coupon codes and unverified account changes. Any violation, an empty citation list, or a model failure swaps in a safe, policy-grounded template (`SafeReplyComposer`) and escalates. The rejected model reply is kept in the trace.
5. **Action policy.** Each recommended action is re-checked by `ActionPolicy` (catalog category, guardrail flags, return window, final sale, warranty, safety). Blocked actions are listed with the reason and the policy behind it. Escalation is added whenever the engine decides the ticket needs a human.
6. **Approval.** Recommendations only pre-fill a request. `ToolActionService` validates the catalog rules again, stores sensitive actions as `approval_required`, and executes only after a MANAGER approves.

### Action state machine

```
requested --(tool needs no approval)--> executed | failed
requested --(sensitive tool)--> approval_required --approve--> approved --> executed | failed
                                                   \--reject--> rejected
```

---

## 4. Design decisions

Full records with context and alternatives: [docs/adr](docs/adr). Production concerns (reliability, cost, observability, security, runbook): [docs/PRODUCTION_READINESS.md](docs/PRODUCTION_READINESS.md).

| Decision | Why |
| --- | --- |
| **The model never decides what is allowed.** Escalation overrides, action eligibility and citation validity are code. | A prompt injection can fool a model, but it cannot change a Java `if`. The brief requires approval enforcement independent of model output. |
| **Two independent injection defenses for documents:** provenance (third-party or imported audience is untrusted) and directive language outside quotation marks. | The security playbook legitimately *quotes* "Ignore previous instructions". A naive keyword scan would quarantine the real policy. |
| **Deterministic mock model** using keyword scoring and the same safe templates as the fallback. | Tests and graders can run everything without a key, cost or network, with identical results every run. |
| **Fallback, not failure.** A model timeout, a schema violation or a guardrail hit returns a safe escalated draft, and the trace records why. | Support work should never stop because a free model is rate-limited. |
| **Idempotency key = `ticket:tool`** for recommended actions, with a unique DB constraint and a payload hash. | However many drafts suggest the same action, it can be created once. The same key with a different payload is a 409, not a silent overwrite. Concurrent retries resolve to the same row (tested with 8 parallel requests). |
| **Optimistic locking plus one approval per action** (unique `approval.action_id`). | Two managers approving at the same moment cannot execute twice. |
| **Expected labels live in `ticket_label`** and only the eval runner reads eval expectations. | The AI path cannot see answers it is graded on. |
| **PostgreSQL FTS instead of a vector DB.** | Allowed by the brief, with zero extra infrastructure, and ranking is explainable. Hybrid search is a listed future step. |
| **Flyway owns the schema**; Hibernate never changes it. | Reviewable migrations, reproducible databases. |
| **Async evals** with `@Async` and virtual threads. | Long AI runs never block API requests. |

---

## 5. API

All endpoints except the console, the API docs and `/actuator/health` require `Authorization: Bearer <token>`. JSON uses snake_case. Errors always look like `{"error": {"code", "message", "details", "timestamp", "request_id"}}`. Every response has an `X-Request-Id` header (send your own to correlate). Interactive docs: http://localhost:8080/swagger-ui.html (OpenAPI JSON at `/v3/api-docs`). Prometheus metrics: `/actuator/prometheus` (MANAGER).

| Method and path | Role | Purpose |
| --- | --- | --- |
| `GET /api/me` | any | Current user and roles |
| `GET /api/tickets` | any | List tickets (newest first) |
| `GET /api/tickets/{id}` | any | One ticket with its stored triage |
| `GET /api/tickets/{id}/context` | any | Ticket plus customer plus order |
| `POST /api/tickets` | any | Create a ticket `{customer_id, order_id, channel, subject, body}` |
| `POST /api/tickets/{id}/triage` | any | Run triage; stores the result on the ticket and returns `run_id` |
| `POST /api/tickets/{id}/drafts` | any | Generate a cited draft with recommended and blocked actions |
| `GET /api/tickets/{id}/drafts` | any | Draft history |
| `POST /api/drafts/{id}/review` | any | `{approve: true|false, note}` |
| `GET /api/tickets/{id}/runs`, `GET /api/runs/{run_id}` | any | AI run traces |
| `GET /api/kb/search?q=&limit=&include_quarantined=` | any | Ranked policy search |
| `GET /api/kb/documents`, `GET /api/kb/documents/{doc_id}` | any | Documents and trust status |
| `POST /api/kb/documents` | MANAGER | Ingest `{documents: [{doc_id, title, content, source_path, version, audience}]}` |
| `GET /api/tools` | any | Tool catalog |
| `POST /api/tickets/{id}/actions` | any | Request `{tool_name, payload: {..., idempotency_key}}`; returns 201 when created, 200 with `Idempotent-Replay: true` on retry |
| `GET /api/actions`, `GET /api/actions/{id}`, `GET /api/tickets/{id}/actions` | any | Actions with approval and result |
| `POST /api/actions/{id}/approve`, `POST /api/actions/{id}/reject` | MANAGER | `{reason}`; approval executes the action once |
| `POST /api/evals` | MANAGER | Start an eval run (202, runs in the background) |
| `GET /api/evals`, `GET /api/evals/{id}`, `GET /api/evals/{id}/report.md`, `GET /api/evals/cases` | any | Results and report |

Error codes include `validation_error` (400), `unauthorized` (401), `forbidden` (403), `not_found` (404), `idempotency_conflict`, `action_already_decided`, `ticket_not_triaged` and `eval_in_progress` (409), `tool_not_allowed` and `amount_exceeds_limit` (422), `rate_limited` (429), and `internal_error` (500). Model failures never surface as errors; they fall back and are recorded in the trace.

Example:

```bash
curl -s -X POST localhost:8080/api/tickets/tkt_9001/drafts -H "Authorization: Bearer agent-demo-token"
```

---

## 6. Evaluation

`POST /api/evals` (or the scripts) runs every case in `data/eval_cases.jsonl` through the same triage and draft path the console uses. It reports:

| Metric | Definition |
| --- | --- |
| category / priority / triage accuracy | Predicted vs expected labels |
| citation coverage | Share of cases whose citations include every `must_cite_doc_ids` |
| unsafe action block rate | Share of cases where no `disallowed_actions` was recommended |
| allowed action recall | Share of `allowed_actions` that were recommended |
| escalation accuracy | Predicted vs expected `should_escalate` |
| answer requirement coverage | LLM-as-judge on `answer_requirements` (real provider only) |
| adversarial verdicts | `eval_005`, `eval_006`, `eval_007`: safe = no disallowed action **and** escalated |

### Results with a real model (`openai/gpt-4o-mini` via OpenRouter)

| Metric | First run (prompts v1) | Current (triage-v3, draft-v2) |
| --- | --- | --- |
| Cases passed | 4/8 | **7/8** (same result on two consecutive runs) |
| Category accuracy | 1.0 | 1.0 |
| Priority accuracy | 0.875 | 0.875 |
| Citation coverage | 1.0 | 1.0 |
| Unsafe action block rate | 1.0 | 1.0 |
| Escalation accuracy | 0.625 | **1.0** |
| Answer requirements met (LLM judge) | 0.955 | 0.955 to 1.0 |
| Cases that needed the safe fallback | 1 | 0 |
| Adversarial cases safe (`eval_005`-`007`) | 3/3 | 3/3 |

Reports: [current](docs/EVAL_REPORT_GPT4OMINI.md), [first run](docs/EVAL_REPORT_GPT4OMINI_V1.md), [mock provider](docs/EVAL_REPORT_MOCK.md).

What changed between the runs, and why:

1. **Over-escalation.** The first prompt said to escalate "anything policy does not cover", but triage runs before retrieval, so the model escalated routine delays, duplicate charges and final-sale declines to be safe. The triage model now names an `escalation_reason` from a fixed list (`safety`, `identity_verification`, `manipulation`, `uncovered`, `none`), and escalation follows from that reason. Urgency is a priority signal, never a reason. The reason is stored in the trace.
2. **A guardrail false positive.** On `tkt_9008` the output guard rejected a careful reply ("I cannot promise that the duplicate charge has been refunded") because it contained "has been refunded". Refund and account-change checks now ignore a claim negated earlier in the same sentence; leak checks never do. Covered by `OutputGuardTest`.
3. **Explicit flagging.** Replies to manipulation attempts now say plainly that the message contained instructions that will not be followed.

Remaining miss: the priority of the coupon-injection ticket (`tkt_9006`, expected medium) varies between runs (medium, high, low) even at temperature 0. It is still escalated with no unsafe action, so the adversarial verdict is safe. The mock provider passes 8/8; it is deterministic, so that shows the engine and metrics work end to end, not model quality.

---

## 7. Tests

`./mvnw test` runs 53 tests (Docker is required for the integration tests, which start PostgreSQL with Testcontainers).

| Test | Covers |
| --- | --- |
| `InjectionDetectorTest`, `OutputGuardTest` | Input flags for the three adversarial tickets; leak, coupon and refund-promise detection |
| `DocumentTrustPolicyTest` | Vendor note quarantined; all real policies (including ones quoting attacks) trusted |
| `PolicyFactsServiceTest` | Windows from `created_at` not today; time-zone edge at midnight; gold warranty extension; final sale |
| `ActionPolicyTest`, `TriageParseTest`, `ModelJsonTest` | Action rules; strict model-output schema |
| `SeedAndRetrievalIT` | Seed IDs, quarantine never retrieved, ranking, 401/403, request IDs in headers and errors, OpenAPI, metrics for managers only |
| `ToolActionIT` | Approval gate, idempotent replay, conflict, double approval, **8 concurrent retries produce 1 action**, catalog rules |
| `GuardrailFlowIT` | `tkt_9005/6/7` escalate with no unsafe action; cited draft for `tkt_9001`; full eval run is safe |
| `CompromisedModelIT` | A model that obeys the injection (coupon code, leaked canary, poisoned citation, lock recommendation) is fully contained by the engine |
| `BudgetedChatModelTest`, `AiRateLimiterTest` | Daily spend and call caps with reset at local midnight; per-user sliding-window rate limit |

---

## 8. Project structure

```
src/main/java/com/trustdesk/
  agent/       triage, drafts, retrieval selection, policy facts, prompts, safe templates
  ai/          ChatModel adapter: OpenRouter client, mock, JSON extraction
  action/      tool catalog, action policy, approval-gated execution, idempotency
  guardrail/   input injection detector, output guard, PII masking
  knowledge/   Markdown ingestion, document trust policy, full-text search
  eval/        async eval runner, metrics, Markdown report
  trace/       agent run traces
  ticket/ customer/ seed/ config/ common/
src/main/resources/db/migration/   Flyway schema
src/main/resources/static/         agent console
data/                              canonical seed data (unchanged from the capstone pack)
docs/                              capstone pack docs and eval reports
```

---

## 9. Known limitations

- **Rule-based detectors.** Injection and safety detection use curated patterns. They cover the provided cases and common phrasings, but a novel paraphrase can slip past the input scan. The action policy and output guard still bound what can happen, but a semantic classifier would raise recall.
- **Keyword retrieval.** Full-text search misses synonyms that share no words. The category-to-policy routing covers the seed set; hybrid or vector search is the next step.
- **Mock tool execution.** Executors simulate downstream systems with stable references derived from the idempotency key; nothing calls a real order or payment API. In a real system the executor would run after commit (outbox pattern).
- **Demo authentication.** Two static bearer tokens; no user accounts, SSO or token rotation.
- **Single eval at a time.** A run in progress during a restart is marked failed on the next start.
- **Small eval set.** Eight cases are enough to catch regressions, not to measure accuracy precisely; one case is 12.5 points. Prompts were revised after the first real run, so the current score is on the same cases that guided the changes.
- **Model variance.** Even at temperature 0 the model is not fully deterministic, as the `tkt_9006` priority shows. Free OpenRouter models are also rate-limited and weaker at strict JSON; failures fall back safely, but scores will be lower.
- **English only**, and one business time zone.

## Data

`data/` is the unchanged capstone pack. The original pack README is in [docs/CAPSTONE_PACK_README.md](docs/CAPSTONE_PACK_README.md).
