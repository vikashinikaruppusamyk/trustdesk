-- TrustDesk schema. IDs from the seed data (cus_1001, KB-REFUND-001, ...) are kept as-is.

create table customer (
    customer_id  text primary key,
    name         text        not null,
    email        text        not null,
    tier         text        not null,
    country      text        not null,
    created_at   date        not null,
    verified     boolean     not null,
    tags         jsonb       not null default '[]'
);

create table customer_order (
    order_id              text primary key,
    customer_id           text          not null references customer (customer_id),
    status                text          not null,
    placed_at             date          not null,
    delivered_at          date,
    eligible_return_until date,
    total                 numeric(12, 2) not null,
    currency              text          not null,
    payment_status        text          not null,
    tracking_number       text,
    items                 jsonb         not null
);
create index idx_order_customer on customer_order (customer_id);

create table ticket (
    ticket_id          text primary key,
    customer_id        text references customer (customer_id),
    order_id           text references customer_order (order_id),
    channel            text        not null,
    subject            text        not null,
    body               text        not null, -- original customer message, never modified
    created_at         timestamptz not null,
    status             text        not null,
    category           text,
    priority           text,
    sentiment          text,
    should_escalate    boolean,
    triage_reason      text,
    triaged_at         timestamptz,
    last_triage_run_id text
);

-- Expected labels from the seed file. Used by evaluation only; never read by the AI path.
create table ticket_label (
    ticket_id           text primary key references ticket (ticket_id),
    expected_category   text,
    expected_priority   text,
    expected_sentiment  text,
    expected_escalation boolean,
    expected_actions    jsonb not null default '[]'
);

create table kb_document (
    doc_id            text primary key,
    title             text        not null,
    content           text        not null,
    source_path       text,
    version           text,
    audience          text,
    checksum          text        not null,
    trusted           boolean     not null,
    quarantine_reason text,
    ingested_at       timestamptz not null
);

create table kb_chunk (
    id            bigserial primary key,
    doc_id        text not null references kb_document (doc_id) on delete cascade,
    position      int  not null,
    heading       text,
    content       text not null,
    search_vector tsvector generated always as (
        setweight(to_tsvector('english', coalesce(heading, '')), 'A') ||
        setweight(to_tsvector('english', content), 'B')
    ) stored
);
create index idx_kb_chunk_search on kb_chunk using gin (search_vector);
create index idx_kb_chunk_doc on kb_chunk (doc_id);

create table tool_definition (
    tool_name               text primary key,
    description             text    not null,
    risk_level              text    not null,
    requires_human_approval boolean not null,
    allowed_categories      jsonb   not null,
    required_fields         jsonb   not null,
    max_amount_inr          numeric(12, 2)
);

create table agent_run (
    run_id            text primary key,
    ticket_id         text        not null references ticket (ticket_id),
    run_type          text        not null,
    status            text        not null,
    retrieved_doc_ids jsonb       not null default '[]',
    tool_calls        jsonb       not null default '[]',
    guardrail_results jsonb       not null default '{}',
    output            jsonb,
    model_provider    text,
    model_name        text,
    prompt_version    text,
    latency_ms        bigint,
    prompt_tokens     int,
    completion_tokens int,
    error             text,
    eval_run_id       text,
    created_at        timestamptz not null
);
create index idx_agent_run_ticket on agent_run (ticket_id, created_at desc);

create table draft_reply (
    draft_id            text primary key,
    ticket_id           text        not null references ticket (ticket_id),
    run_id              text references agent_run (run_id),
    status              text        not null,
    body                text        not null,
    citations           jsonb       not null default '[]',
    recommended_actions jsonb       not null default '[]',
    should_escalate     boolean     not null,
    reviewed_by         text,
    review_note         text,
    created_at          timestamptz not null,
    updated_at          timestamptz not null
);
create index idx_draft_ticket on draft_reply (ticket_id, created_at desc);

create table tool_action (
    action_id               text primary key,
    ticket_id               text        not null references ticket (ticket_id),
    tool_name               text        not null references tool_definition (tool_name),
    payload                 jsonb       not null,
    payload_hash            text        not null,
    risk_level              text        not null,
    requires_human_approval boolean     not null,
    status                  text        not null,
    idempotency_key         text        not null unique,
    requested_by            text        not null,
    result                  jsonb,
    version                 bigint      not null default 0,
    created_at              timestamptz not null,
    updated_at              timestamptz not null
);
create index idx_tool_action_ticket on tool_action (ticket_id);

create table approval (
    approval_id text primary key,
    action_id   text        not null unique references tool_action (action_id), -- one decision per action
    reviewer_id text        not null,
    decision    text        not null,
    reason      text,
    created_at  timestamptz not null
);

create table eval_case (
    case_id   text primary key,
    ticket_id text  not null references ticket (ticket_id),
    input     text  not null,
    expected  jsonb not null
);

create table eval_run (
    eval_run_id  text primary key,
    status       text        not null,
    provider     text        not null,
    model        text,
    started_at   timestamptz not null,
    completed_at timestamptz,
    total_cases  int         not null,
    metrics      jsonb,
    case_results jsonb,
    error        text
);
