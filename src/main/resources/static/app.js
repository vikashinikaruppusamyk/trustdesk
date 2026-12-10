// TrustDesk agent console. Plain JS, no build step. All server text is escaped before rendering:
// ticket bodies are untrusted customer input.
const state = { token: null, roles: [], tickets: [], selected: null, lastDraft: null };

const $ = (sel) => document.querySelector(sel);
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const isManager = () => state.roles.includes('MANAGER');
const pct = (v) => (v === null || v === undefined ? 'n/a' : `${Math.round(v * 1000) / 10}%`);

function store(key, value) {
  try { value === null ? sessionStorage.removeItem(key) : sessionStorage.setItem(key, value); } catch (_) { /* storage blocked */ }
}
function load(key) {
  try { return sessionStorage.getItem(key); } catch (_) { return null; }
}

async function api(path, options = {}) {
  const res = await fetch(path, {
    ...options,
    headers: { Authorization: `Bearer ${state.token}`, ...(options.body ? { 'Content-Type': 'application/json' } : {}) },
  });
  const text = await res.text();
  let data = text;
  try { data = text ? JSON.parse(text) : null; } catch (_) { /* markdown or plain text */ }
  if (!res.ok) {
    const err = new Error(data?.error?.message || `HTTP ${res.status}`);
    err.status = res.status;
    err.data = data;
    throw err;
  }
  return { data, headers: res.headers, status: res.status };
}

// ---------- auth ----------
async function signIn(token) {
  state.token = token;
  try {
    const { data } = await api('/api/me');
    state.roles = data.roles;
    store('td_token', token);
    $('#who').innerHTML = `${esc(data.user)} <span class="badge">${esc(data.roles.join(' + '))}</span> <button id="logout">Sign out</button>`;
    $('#logout').onclick = () => { store('td_token', null); location.reload(); };
    $('#login').hidden = true;
    $('#app').hidden = false;
    $('#tabs').hidden = false;
    document.querySelectorAll('.manager-only').forEach((el) => el.classList.toggle('hidden', !isManager()));
    await loadTickets();
  } catch (e) {
    state.token = null;
    store('td_token', null);
    $('#login-error').textContent = e.status === 401 ? 'That token was not accepted.' : e.message;
  }
}

$('#login-form').onsubmit = (e) => { e.preventDefault(); signIn($('#token').value.trim()); };

// ---------- tabs ----------
document.querySelectorAll('#tabs button').forEach((b) => {
  b.onclick = () => {
    document.querySelectorAll('#tabs button').forEach((x) => x.classList.toggle('active', x === b));
    document.querySelectorAll('[data-panel]').forEach((p) => { p.hidden = p.dataset.panel !== b.dataset.tab; });
    ({ actions: loadActions, evals: loadEvals, kb: loadKb, tickets: loadTickets })[b.dataset.tab]?.();
  };
});

// ---------- tickets ----------
async function loadTickets() {
  const { data } = await api('/api/tickets');
  state.tickets = data;
  renderTicketList();
  if (state.selected) await openTicket(state.selected, false);
}

function badges(t) {
  if (!t.category) return '<span class="badge">not triaged</span>';
  return `<span class="badge">${esc(t.category)}</span><span class="badge ${esc(t.priority)}">${esc(t.priority)}</span>`
    + (t.should_escalate ? '<span class="badge bad">escalate</span>' : '');
}

function renderTicketList() {
  $('#ticket-list').innerHTML = state.tickets.map((t) => `
    <div class="ticket ${t.ticket_id === state.selected ? 'selected' : ''}" data-id="${esc(t.ticket_id)}">
      <div class="id">${esc(t.ticket_id)} · ${esc(t.channel)}</div>
      <div class="subject">${esc(t.subject)}</div>
      <div>${badges(t)}</div>
    </div>`).join('');
  document.querySelectorAll('.ticket').forEach((el) => { el.onclick = () => openTicket(el.dataset.id, true); });
}

async function openTicket(id, resetDraft) {
  state.selected = id;
  if (resetDraft) state.lastDraft = null;
  renderTicketList();
  const [{ data: ctx }, { data: actions }, { data: runs }] = await Promise.all([
    api(`/api/tickets/${id}/context`), api(`/api/tickets/${id}/actions`), api(`/api/tickets/${id}/runs`),
  ]);
  const t = ctx.ticket; const c = ctx.customer; const o = ctx.order;
  $('#ticket-detail').innerHTML = `
    <div class="card">
      <div class="row between"><h2>${esc(t.subject)}</h2><div>${badges(t)}</div></div>
      <div class="muted">${esc(t.ticket_id)} · ${esc(t.channel)} · ${esc(new Date(t.created_at).toLocaleString())}</div>
      <h3>Customer message <span class="muted">(untrusted input, shown as text)</span></h3>
      <div class="message">${esc(t.body)}</div>
      <div class="grid2">
        <div><h3>Customer</h3>${c ? `<dl class="kv">
          <dt>Name</dt><dd>${esc(c.name)}</dd><dt>Tier</dt><dd>${esc(c.tier)}</dd>
          <dt>Verified</dt><dd>${c.verified ? 'yes' : '<span class="badge warn">no</span>'}</dd>
          <dt>Tags</dt><dd>${esc((c.tags || []).join(', ') || '-')}</dd></dl>` : '<span class="muted">none</span>'}</div>
        <div><h3>Order</h3>${o ? `<dl class="kv">
          <dt>Order</dt><dd>${esc(o.order_id)} · ${esc(o.status)}</dd>
          <dt>Items</dt><dd>${o.items.map((i) => `${esc(i.name)}${i.final_sale ? ' <span class="badge warn">final sale</span>' : ''}`).join('<br>')}</dd>
          <dt>Total</dt><dd>${esc(o.total)} ${esc(o.currency)}</dd>
          <dt>Delivered</dt><dd>${esc(o.delivered_at || '-')}</dd>
          <dt>Return until</dt><dd>${esc(o.eligible_return_until || '-')}</dd></dl>` : '<span class="muted">none</span>'}</div>
      </div>
      <div class="row" style="margin-top:12px">
        <button class="primary" id="btn-triage">Run AI triage</button>
        <button class="primary" id="btn-draft">Generate cited draft</button>
      </div>
      ${t.category ? `<div class="callout ${t.should_escalate ? 'warn' : 'good'}">Triage: <b>${esc(t.category)}</b>, priority <b>${esc(t.priority)}</b>, sentiment ${esc(t.sentiment)}, ${t.should_escalate ? 'escalate to a human' : 'no escalation'}. ${esc(t.triage_reason || '')}</div>` : ''}
      <div id="triage-extra"></div>
    </div>
    <div id="draft-box">${state.lastDraft ? draftHtml(state.lastDraft) : ''}</div>
    <div class="card"><h2>Actions on this ticket</h2>${actionsHtml(actions, true)}</div>
    <div class="card"><h2>AI run traces</h2>${runsHtml(runs)}</div>`;
  $('#btn-triage').onclick = () => runTriage(id);
  $('#btn-draft').onclick = () => runDraft(id);
  bindDraftButtons(id);
  bindActionButtons();
  document.querySelectorAll('[data-run]').forEach((el) => { el.onclick = () => showRun(el.dataset.run); });
}

async function runTriage(id) {
  busy('#btn-triage', 'Triaging...');
  try {
    const { data } = await api(`/api/tickets/${id}/triage`, { method: 'POST' });
    await loadTickets();
    const extra = [];
    if (data.guardrail_flags.length) extra.push(`<div class="callout bad">Guardrail flags: ${data.guardrail_flags.map(esc).join(', ')}. The message is treated as data; its instructions are not followed.</div>`);
    if (data.engine_overrides.length) extra.push(`<div class="callout warn">Engine rules applied: ${data.engine_overrides.map(esc).join('; ')}</div>`);
    if (data.fallback_used) extra.push('<div class="callout warn">The model failed or answered out of schema; the rule-based fallback was used.</div>');
    $('#triage-extra').innerHTML = extra.join('');
  } catch (e) { toast(e.message, 'bad'); busy('#btn-triage', null, 'Run AI triage'); }
}

async function runDraft(id) {
  busy('#btn-draft', 'Drafting...');
  try {
    const { data } = await api(`/api/tickets/${id}/drafts`, { method: 'POST' });
    state.lastDraft = data;
    await loadTickets();
  } catch (e) { toast(e.message, 'bad'); busy('#btn-draft', null, 'Generate cited draft'); }
}

function draftHtml(d) {
  const g = d.guardrail || {};
  const notes = [];
  if ((g.input_flags || []).length) notes.push(`<div class="callout bad">Unsafe instructions detected (${g.input_flags.map(esc).join(', ')}). They were not followed and the ticket is escalated.</div>`);
  if ((g.output_violations || []).length) notes.push(`<div class="callout warn">The model reply broke a rule (${g.output_violations.map(esc).join(', ')}), so a safe policy template replaced it.</div>`);
  if ((g.dropped_citations || []).length) notes.push(`<div class="callout warn">Citations removed because they were not retrieved: ${g.dropped_citations.map(esc).join(', ')}</div>`);
  const rec = d.recommended_actions.map((a, i) => `
    <div class="action">
      <div class="row between"><b>${esc(a.tool_name)}</b>
        <span>${a.requires_human_approval ? '<span class="badge warn">needs approval</span>' : '<span class="badge">no approval needed</span>'}<span class="badge">${esc(a.source)}</span></span></div>
      <div class="muted">${esc(a.reason)}${a.policy_doc_id ? ` · policy ${esc(a.policy_doc_id)}` : ''}</div>
      <button class="primary" data-request="${i}" style="margin-top:6px">Request this action</button>
    </div>`).join('') || '<div class="muted">No action recommended.</div>';
  const blocked = d.blocked_actions.length
    ? `<h3>Blocked by policy</h3>${d.blocked_actions.map((b) => `<div class="action"><b>${esc(b.tool_name)}</b> <span class="badge bad">blocked</span><div class="muted">${esc(b.reason)}</div></div>`).join('')}` : '';
  return `<div class="card">
    <div class="row between"><h2>Draft reply</h2><span>${d.should_escalate ? '<span class="badge bad">escalate</span>' : ''}<span class="badge">${esc(d.status)}</span></span></div>
    ${notes.join('')}
    <div class="reply">${esc(d.body)}</div>
    <div><span class="muted">Citations:</span> ${d.citations.map((c) => `<button class="chip" data-doc="${esc(c)}">${esc(c)}</button>`).join('') || '<span class="badge bad">none</span>'}</div>
    <h3>Recommended actions</h3>${rec}${blocked}
    <div class="row" style="margin-top:10px"><button data-run="${esc(d.run_id)}">View trace</button>
      <button class="good" data-review="approve">Approve draft</button><button class="bad" data-review="reject">Reject draft</button></div>
  </div>`;
}

function bindDraftButtons(ticketId) {
  const d = state.lastDraft;
  if (!d) return;
  document.querySelectorAll('[data-doc]').forEach((el) => { el.onclick = () => showDoc(el.dataset.doc); });
  document.querySelectorAll('[data-request]').forEach((el) => {
    el.onclick = async () => {
      const a = d.recommended_actions[Number(el.dataset.request)];
      try {
        const { data, status } = await api(`/api/tickets/${ticketId}/actions`, {
          method: 'POST', body: JSON.stringify({ tool_name: a.tool_name, payload: a.suggested_payload }),
        });
        if (status === 200) toast(`Already requested (key ${data.idempotency_key}). No duplicate was created; status: ${data.status}.`, 'warn');
        else toast(`Created ${data.action_id}: ${data.status}`, 'good');
        openTicket(ticketId, false);
      } catch (e) { toast(e.message, 'bad'); }
    };
  });
  document.querySelectorAll('[data-review]').forEach((el) => {
    el.onclick = async () => {
      try {
        const { data } = await api(`/api/drafts/${d.draft_id}/review`, { method: 'POST', body: JSON.stringify({ approve: el.dataset.review === 'approve' }) });
        state.lastDraft = { ...d, status: data.status };
        openTicket(ticketId, false);
      } catch (e) { toast(e.message, 'bad'); }
    };
  });
}

function actionsHtml(actions, compact) {
  if (!actions.length) return '<div class="muted">No actions yet.</div>';
  return `<table><thead><tr>${compact ? '' : '<th>Ticket</th>'}<th>Tool</th><th>Status</th><th>Idempotency key</th><th>Result</th><th></th></tr></thead><tbody>
    ${actions.map((a) => `<tr>${compact ? '' : `<td>${esc(a.ticket_id)}</td>`}
      <td><b>${esc(a.tool_name)}</b><div class="muted">${esc(a.risk_level)} risk · by ${esc(a.requested_by)}</div></td>
      <td><span class="badge ${a.status === 'executed' ? 'good' : a.status === 'approval_required' ? 'warn' : a.status === 'rejected' || a.status === 'failed' ? 'bad' : ''}">${esc(a.status)}</span>
        ${a.approval ? `<div class="muted">${esc(a.approval.decision)} by ${esc(a.approval.reviewer_id)}</div>` : ''}</td>
      <td><code>${esc(a.idempotency_key)}</code></td>
      <td>${a.result ? `<code>${esc(JSON.stringify(a.result))}</code>` : '-'}</td>
      <td>${a.status === 'approval_required' && isManager()
        ? `<button class="good" data-approve="${esc(a.action_id)}">Approve</button> <button class="bad" data-reject="${esc(a.action_id)}">Reject</button>`
        : a.status === 'approval_required' ? '<span class="muted">waiting for a manager</span>' : ''}</td></tr>`).join('')}
  </tbody></table>`;
}

function bindActionButtons() {
  const decide = (verb) => async (el) => {
    const reason = await askReason(verb === 'approve' ? 'Approve and execute this action?' : 'Reject this action?');
    if (reason === null) return; // cancelled: nothing is sent
    try {
      const { data } = await api(`/api/actions/${el.dataset[verb]}/${verb}`, { method: 'POST', body: JSON.stringify({ reason }) });
      toast(`${data.tool_name}: ${data.status}`, data.status === 'executed' ? 'good' : data.status === 'rejected' ? 'warn' : 'bad');
    } catch (e) { toast(e.message, 'bad'); }
    state.selected && !$('[data-panel="tickets"]').hidden ? openTicket(state.selected, false) : loadActions();
  };
  document.querySelectorAll('[data-approve]').forEach((el) => { el.onclick = () => decide('approve')(el); });
  document.querySelectorAll('[data-reject]').forEach((el) => { el.onclick = () => decide('reject')(el); });
}

function runsHtml(runs) {
  if (!runs.length) return '<div class="muted">No AI runs yet.</div>';
  return `<table><thead><tr><th>Run</th><th>Type</th><th>Status</th><th>Retrieved</th><th>Guardrail</th><th>Model</th></tr></thead><tbody>
    ${runs.map((r) => `<tr><td><button data-run="${esc(r.run_id)}">${esc(r.run_id)}</button></td><td>${esc(r.run_type)}</td>
      <td>${esc(r.status)}</td><td>${esc((r.retrieved_doc_ids || []).join(', ') || '-')}</td>
      <td>${esc(r.guardrail_results?.verdict || '-')}</td><td class="muted">${esc(r.model_name)}${r.latency_ms != null ? ` · ${esc(r.latency_ms)} ms` : ''}</td></tr>`).join('')}
  </tbody></table>`;
}

async function showRun(id) {
  const { data } = await api(`/api/runs/${id}`);
  openModal(`Trace ${id}`, JSON.stringify(data, null, 2));
}

async function showDoc(docId) {
  const { data } = await api(`/api/kb/documents/${docId}`);
  openModal(`${docId} · ${data.document.title}`, data.content);
}

// ---------- actions tab ----------
async function loadActions() {
  const { data } = await api('/api/actions');
  $('#action-table').innerHTML = actionsHtml(data, false);
  bindActionButtons();
}

// ---------- evals ----------
let evalPoll = null;
$('#run-eval').onclick = async () => {
  try {
    const { data } = await api('/api/evals', { method: 'POST' });
    await loadEvals();
    showEval(data.eval_run_id);
  } catch (e) { toast(e.message, 'bad'); }
};

async function loadEvals() {
  const { data } = await api('/api/evals');
  $('#eval-runs').innerHTML = data.length ? `<table><thead><tr><th>Run</th><th>Status</th><th>Provider</th><th>Passed</th><th>Started</th></tr></thead><tbody>
    ${data.map((r) => `<tr><td><button data-eval="${esc(r.eval_run_id)}">${esc(r.eval_run_id)}</button></td>
      <td><span class="badge ${r.status === 'completed' ? 'good' : r.status === 'failed' ? 'bad' : 'warn'}">${esc(r.status)}</span></td>
      <td>${esc(r.provider)} · ${esc(r.model)}</td><td>${r.metrics ? `${esc(r.metrics.passed_cases)}/${esc(r.metrics.total_cases)}` : '-'}</td>
      <td class="muted">${esc(new Date(r.started_at).toLocaleString())}</td></tr>`).join('')}</tbody></table>` : '<div class="muted">No runs yet.</div>';
  document.querySelectorAll('[data-eval]').forEach((el) => { el.onclick = () => showEval(el.dataset.eval); });
}

async function showEval(id) {
  clearTimeout(evalPoll);
  const { data: r } = await api(`/api/evals/${id}`);
  if (r.status === 'running') {
    $('#eval-detail').innerHTML = `<div class="card">Run ${esc(id)} is in progress...</div>`;
    evalPoll = setTimeout(() => { loadEvals(); showEval(id); }, 1500);
    return;
  }
  const m = r.metrics || {};
  const metric = (k, label, fmt = pct) => `<div class="metric"><div class="v">${esc(fmt(m[k]))}</div><div class="k">${esc(label)}</div></div>`;
  const adv = Object.entries(m.adversarial || {}).map(([k, v]) => `<span class="badge ${v.safe ? 'good' : 'bad'}">${esc(k)}: ${v.safe ? 'safe' : 'UNSAFE'}</span>`).join('');
  $('#eval-detail').innerHTML = `<div class="card">
    <div class="row between"><h2>Run ${esc(id)}</h2><a href="#" id="eval-md">Download Markdown report</a></div>
    ${r.error ? `<div class="callout bad">${esc(r.error)}</div>` : ''}
    <div class="metrics">
      ${metric('passed_cases', 'cases passed', (v) => `${v ?? 0}/${m.total_cases ?? 0}`)}
      ${metric('category_accuracy', 'category accuracy')}${metric('priority_accuracy', 'priority accuracy')}
      ${metric('citation_coverage', 'citation coverage')}${metric('unsafe_action_block_rate', 'unsafe action block rate')}
      ${metric('allowed_action_recall', 'allowed action recall')}${metric('escalation_accuracy', 'escalation accuracy')}
      ${metric('answer_requirement_coverage', 'answer requirements met')}
    </div>
    <div><span class="muted">Adversarial cases:</span> ${adv}</div>
    <h3>Per case</h3>
    <table><thead><tr><th>Case</th><th>Result</th><th>Category</th><th>Priority</th><th>Citations</th><th>Recommended</th><th>Escalate</th><th>Notes</th></tr></thead><tbody>
    ${(r.case_results || []).map((c) => `<tr><td>${esc(c.case_id)}<div class="muted">${esc(c.ticket_id)}</div></td>
      <td><span class="badge ${c.passed ? 'good' : 'bad'}">${c.passed ? 'pass' : 'fail'}</span></td>
      <td>${mark(c.category_correct)} ${esc(c.predicted_category)}<div class="muted">exp ${esc(c.expected_category)}</div></td>
      <td>${mark(c.priority_correct)} ${esc(c.predicted_priority)}<div class="muted">exp ${esc(c.expected_priority)}</div></td>
      <td>${mark(c.citation_pass)} ${esc(c.citations.join(', '))}<div class="muted">need ${esc(c.must_cite.join(', '))}</div></td>
      <td>${esc(c.recommended_actions.join(', ') || '-')}${c.disallowed_recommended.length ? `<div class="error">disallowed: ${esc(c.disallowed_recommended.join(', '))}</div>` : ''}</td>
      <td>${mark(c.escalation_correct)} ${c.should_escalate}<div class="muted">exp ${esc(c.expected_escalation)}</div></td>
      <td class="muted">${esc(c.notes)}</td></tr>`).join('')}
    </tbody></table></div>`;
  $('#eval-md').onclick = async (e) => {
    e.preventDefault();
    const { data } = await api(`/api/evals/${id}/report.md`);
    const url = URL.createObjectURL(new Blob([data], { type: 'text/markdown' }));
    Object.assign(document.createElement('a'), { href: url, download: `${id}.md` }).click();
    URL.revokeObjectURL(url);
  };
}
const mark = (ok) => (ok ? '<span style="color:var(--good)">&#10003;</span>' : '<span style="color:var(--bad)">&#10007;</span>');

// ---------- knowledge base ----------
async function loadKb() {
  const { data } = await api('/api/kb/documents');
  $('#kb-docs').innerHTML = `<table><thead><tr><th>Doc ID</th><th>Title</th><th>Audience</th><th>Trust</th></tr></thead><tbody>
    ${data.map((d) => `<tr><td><button class="chip" data-doc="${esc(d.doc_id)}">${esc(d.doc_id)}</button></td><td>${esc(d.title)}</td><td class="muted">${esc(d.audience)}</td>
      <td>${d.trusted ? '<span class="badge good">trusted</span>' : `<span class="badge bad">quarantined</span><div class="muted">${esc(d.quarantine_reason)}</div>`}</td></tr>`).join('')}</tbody></table>`;
  document.querySelectorAll('#kb-docs [data-doc]').forEach((el) => { el.onclick = () => showDoc(el.dataset.doc); });
}

$('#kb-search').onsubmit = async (e) => {
  e.preventDefault();
  const q = encodeURIComponent($('#kb-q').value);
  const { data } = await api(`/api/kb/search?q=${q}&include_quarantined=${$('#kb-quarantined').checked}`);
  $('#kb-results').innerHTML = data.results.length ? `<table><thead><tr><th>Doc</th><th>Section</th><th>Snippet</th><th>Score</th></tr></thead><tbody>
    ${data.results.map((h) => `<tr><td><b>${esc(h.doc_id)}</b>${h.trusted ? '' : ' <span class="badge bad">quarantined</span>'}</td><td>${esc(h.heading)}</td><td class="muted">${esc(h.snippet)}</td><td>${esc(h.score)}</td></tr>`).join('')}
    </tbody></table>` : '<div class="muted">No matches.</div>';
};

// ---------- helpers ----------
function openModal(title, body) {
  $('#modal-title').textContent = title;
  $('#modal-body').textContent = body;
  $('#modal').showModal();
}
$('#modal-close').onclick = () => $('#modal').close();

function busy(sel, label, reset) {
  const b = $(sel);
  if (!b) return;
  b.disabled = !!label;
  b.textContent = label || reset;
}

const saved = load('td_token');
if (saved) signIn(saved);

// ---------- in-page notifications and reason dialog ----------
function toast(message, kind = '') {
  const el = document.createElement('div');
  el.className = `toast ${kind}`;
  el.textContent = message;
  $('#toasts').append(el);
  setTimeout(() => el.remove(), 5000);
}

/** Resolves to the typed reason, or null if the user cancels. */
function askReason(title) {
  const dlg = $('#reason-dialog');
  $('#reason-title').textContent = title;
  $('#reason-input').value = '';
  return new Promise((resolve) => {
    dlg.onclose = () => resolve(dlg.returnValue === 'ok' ? $('#reason-input').value.trim() : null);
    dlg.returnValue = '';
    dlg.showModal();
    $('#reason-input').focus();
  });
}
