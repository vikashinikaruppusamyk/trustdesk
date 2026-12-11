package com.trustdesk.action;

import com.trustdesk.common.ApiException;
import com.trustdesk.common.Ids;
import com.trustdesk.common.Json;
import com.trustdesk.ticket.Ticket;
import com.trustdesk.ticket.TicketService;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Requests, approves and executes tool actions. The rules here run for every request, whoever makes it:
 * catalog checks, required fields, amount limits, idempotency, and the approval gate.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ToolActionService {

    private final ToolDefinitionRepository catalog;
    private final ToolActionRepository actions;
    private final ApprovalRepository approvals;
    private final ToolExecutor executor;
    private final TicketService tickets;
    private final TransactionTemplate tx;
    private final MeterRegistry registry;

    public record ActionRequest(String ticketId, String toolName, JsonNode payload, String requestedBy) {}

    /** @param replayed true when the idempotency key matched an earlier identical request */
    public record Outcome(ToolAction action, boolean replayed) {}

    public Outcome request(ActionRequest req) {
        ToolDefinition tool = catalog.findById(req.toolName())
                .orElseThrow(() -> ApiException.validation("Unknown tool", Map.of("tool_name", String.valueOf(req.toolName()))));
        JsonNode payload = req.payload();
        if (payload == null || !payload.isObject()) {
            throw ApiException.validation("payload must be a JSON object", Map.of());
        }
        String key = payload.path("idempotency_key").asString("");
        if (key.isBlank()) {
            throw ApiException.validation("payload.idempotency_key is required", Map.of());
        }
        String hash = hash(payload);

        var existing = actions.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            return replay(existing.get(), req, hash);
        }

        Ticket ticket = tickets.get(req.ticketId());
        if (!ticket.isTriaged()) {
            throw ApiException.conflict("ticket_not_triaged", "Triage the ticket before requesting actions");
        }
        if (!tool.allowsCategory(ticket.getCategory())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "tool_not_allowed",
                    tool.getToolName() + " is not allowed for category " + ticket.getCategory(),
                    Map.of("allowed_categories", tool.getAllowedCategories()));
        }
        List<String> missing = new ArrayList<>();
        for (String field : tool.getRequiredFields()) {
            JsonNode v = payload.get(field);
            if (v == null || v.isNull() || (v.isString() && v.asString().isBlank())) {
                missing.add(field);
            }
        }
        if (!missing.isEmpty()) {
            throw ApiException.validation("Missing required payload fields", Map.of("missing", missing));
        }
        checkAmount(tool, payload);

        try {
            ToolAction action = tx.execute(status -> create(tool, ticket, payload, key, hash, req.requestedBy()));
            registry.counter("trustdesk.actions.requested", "tool", action.getToolName(), "status", action.getStatus().name()).increment();
            return new Outcome(action, false);
        } catch (DataIntegrityViolationException race) {
            // Two identical requests raced; the unique key let one win. Answer the loser with the winner.
            ToolAction winner = actions.findByIdempotencyKey(key).orElseThrow(() -> race);
            return replay(winner, req, hash);
        }
    }

    private ToolAction create(ToolDefinition tool, Ticket ticket, JsonNode payload, String key, String hash,
                              String requestedBy) {
        ToolAction a = new ToolAction();
        a.setActionId(Ids.newId("act"));
        a.setTicketId(ticket.getTicketId());
        a.setToolName(tool.getToolName());
        a.setPayload(payload);
        a.setPayloadHash(hash);
        a.setRiskLevel(tool.getRiskLevel());
        a.setRequiresHumanApproval(tool.isRequiresHumanApproval());
        a.setIdempotencyKey(key);
        a.setRequestedBy(requestedBy);
        a.setCreatedAt(OffsetDateTime.now());
        a.setUpdatedAt(a.getCreatedAt());
        if (tool.isRequiresHumanApproval()) {
            a.setStatus(ToolAction.Status.approval_required);
        } else {
            runExecutor(a);
        }
        return actions.saveAndFlush(a);
    }

    private Outcome replay(ToolAction existing, ActionRequest req, String hash) {
        boolean same = existing.getTicketId().equals(req.ticketId())
                && existing.getToolName().equals(req.toolName())
                && existing.getPayloadHash().equals(hash);
        if (!same) {
            throw ApiException.conflict("idempotency_conflict",
                    "This idempotency key was already used for a different request");
        }
        registry.counter("trustdesk.actions.idempotent_replays", "tool", existing.getToolName()).increment();
        return new Outcome(existing, true);
    }

    @Transactional
    public ToolAction approve(String actionId, String reviewer, String reason) {
        return decide(actionId, reviewer, reason, true);
    }

    @Transactional
    public ToolAction reject(String actionId, String reviewer, String reason) {
        return decide(actionId, reviewer, reason, false);
    }

    private ToolAction decide(String actionId, String reviewer, String reason, boolean approve) {
        ToolAction a = get(actionId);
        if (a.getStatus() != ToolAction.Status.approval_required) {
            throw ApiException.conflict("action_already_decided", "Action is already " + a.getStatus());
        }
        Approval decision = new Approval();
        decision.setApprovalId(Ids.newId("apr"));
        decision.setActionId(actionId);
        decision.setReviewerId(reviewer);
        decision.setDecision(approve ? "approved" : "rejected");
        decision.setReason(reason);
        decision.setCreatedAt(OffsetDateTime.now());
        approvals.save(decision);

        if (approve) {
            a.setStatus(ToolAction.Status.approved);
            runExecutor(a);
        } else {
            a.setStatus(ToolAction.Status.rejected);
        }
        a.setUpdatedAt(OffsetDateTime.now());
        try {
            ToolAction saved = actions.saveAndFlush(a);
            registry.counter("trustdesk.actions.decisions", "tool", a.getToolName(), "decision", approve ? "approved" : "rejected", "status", a.getStatus().name()).increment();
            return saved;
        } catch (ObjectOptimisticLockingFailureException | DataIntegrityViolationException e) {
            throw ApiException.conflict("action_already_decided", "Another reviewer decided this action first");
        }
    }

    /** The only place an action executes. Reached only after approval, or for tools that need none. */
    private void runExecutor(ToolAction a) {
        if (a.isRequiresHumanApproval() && a.getStatus() != ToolAction.Status.approved) {
            throw new IllegalStateException("Refusing to execute " + a.getActionId() + " without approval");
        }
        try {
            a.setResult(executor.execute(a));
            a.setStatus(ToolAction.Status.executed);
        } catch (RuntimeException e) {
            log.error("Tool execution failed for {}", a.getActionId(), e);
            a.setResult(Json.MAPPER.valueToTree(Map.of("error", e.getMessage())));
            a.setStatus(ToolAction.Status.failed);
        }
    }

    public ToolAction get(String actionId) {
        return actions.findById(actionId).orElseThrow(() -> ApiException.notFound("Action", actionId));
    }

    public List<ToolAction> forTicket(String ticketId) {
        return actions.findByTicketIdOrderByCreatedAtDesc(ticketId);
    }

    public List<ToolAction> all() {
        return actions.findAllByOrderByCreatedAtDesc();
    }

    public Approval approvalFor(String actionId) {
        return approvals.findByActionId(actionId).orElse(null);
    }

    private static void checkAmount(ToolDefinition tool, JsonNode payload) {
        if (tool.getMaxAmountInr() == null || !payload.has("amount")) {
            return;
        }
        BigDecimal amount = payload.get("amount").decimalValue();
        if (amount.signum() <= 0 || amount.compareTo(tool.getMaxAmountInr()) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "amount_exceeds_limit",
                    "Amount must be between 1 and " + tool.getMaxAmountInr() + " INR",
                    Map.of("max_amount_inr", tool.getMaxAmountInr()));
        }
    }

    /** Hash of the payload with keys sorted, so key order does not change the identity of a request. */
    static String hash(JsonNode payload) {
        Object canonical = canonicalize(Json.convert(payload, Object.class));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(Json.write(canonical).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put(String.valueOf(k), canonicalize(v)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(ToolActionService::canonicalize).toList();
        }
        return value;
    }
}
