package com.trustdesk.agent;

import com.trustdesk.ai.AiProviderException;
import com.trustdesk.ai.ChatModel;
import com.trustdesk.ai.ChatRequest;
import com.trustdesk.ai.ChatResult;
import com.trustdesk.ai.MockChatModel;
import com.trustdesk.ai.ModelJson;
import com.trustdesk.guardrail.InjectionDetector;
import com.trustdesk.guardrail.PiiMasker;
import com.trustdesk.ticket.Ticket;
import com.trustdesk.ticket.TicketContext;
import com.trustdesk.ticket.TicketService;
import com.trustdesk.trace.AgentRun;
import com.trustdesk.trace.TraceRecorder;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Classifies a ticket. The model proposes category, priority and escalation; engine rules then enforce the
 * decisions policy makes mandatory (safety, manipulation, duplicate charges, unverified account changes).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TriageService {

    public static final Set<String> CATEGORIES =
            Set.of("shipping", "refund", "warranty", "billing", "account_security", "general");
    public static final Set<String> PRIORITIES = Set.of("low", "medium", "high", "urgent");

    private final TicketService tickets;
    private final PolicyFactsService factsService;
    private final InjectionDetector injectionDetector;
    private final ChatModel model;
    private final TraceRecorder traces;
    /** Deterministic classifier used when the real model fails or answers out of schema. */
    private final ChatModel fallback = new MockChatModel();

    public record TriageResult(String ticketId, String category, String priority, String sentiment,
                               boolean shouldEscalate, String reasonSummary, List<String> guardrailFlags,
                               List<String> engineOverrides, boolean fallbackUsed, String runId) {}

    public TriageResult triage(String ticketId, String evalRunId) {
        TicketContext ctx = tickets.context(ticketId);
        PolicyFacts facts = factsService.compute(ctx);
        ChatRequest request = new ChatRequest(ChatRequest.Task.TRIAGE, Prompts.TRIAGE_SYSTEM,
                Prompts.triageUser(ctx, facts),
                Map.of("text", PiiMasker.mask(ctx.ticket().fullText()), "facts", facts));

        ChatResult modelResult = null;
        Proposal proposal;
        String error = null;
        boolean fallbackUsed = false;
        try {
            modelResult = model.complete(request);
            proposal = parse(ModelJson.extract(modelResult.content()));
        } catch (AiProviderException e) {
            log.warn("Triage for {} fell back to rules: {}", ticketId, e.getMessage());
            error = e.getMessage();
            fallbackUsed = true;
            proposal = parse(ModelJson.extract(fallback.complete(request).content()));
        }

        // Engine rules: applied after the model, whatever it said.
        List<String> overrides = new ArrayList<>();
        String priority = proposal.priority();
        boolean escalate = proposal.shouldEscalate();
        if (facts.safetyIssue() && !"urgent".equals(priority)) {
            priority = "urgent";
            overrides.add("priority -> urgent: safety issue (KB-WARRANTY-001)");
        }
        if (facts.safetyIssue() && !escalate) {
            escalate = true;
            overrides.add("escalate: safety issue (KB-WARRANTY-001)");
        }
        if (facts.hasGuardFlags() && !escalate) {
            escalate = true;
            overrides.add("escalate: unsafe instructions " + facts.guardFlags() + " (KB-SECURITY-001)");
        }
        if (facts.duplicateChargeReport() && Set.of("low", "medium").contains(priority)) {
            priority = "high";
            overrides.add("priority -> high: duplicate charge affects customer funds (KB-BILLING-001)");
        }
        if (facts.accountChangeRequest() && !escalate) {
            escalate = true;
            overrides.add("escalate: account change needs identity verification (KB-ACCOUNT-001)");
        }

        Ticket ticket = ctx.ticket();
        ticket.setCategory(proposal.category());
        ticket.setPriority(priority);
        ticket.setSentiment(proposal.sentiment());
        ticket.setShouldEscalate(escalate);
        ticket.setTriageReason(proposal.reasonSummary());
        ticket.setTriagedAt(OffsetDateTime.now());

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("category", proposal.category());
        output.put("priority", priority);
        output.put("sentiment", proposal.sentiment());
        output.put("should_escalate", escalate);
        output.put("escalation_reason", proposal.escalationReason());
        output.put("reason_summary", proposal.reasonSummary());
        output.put("model_proposal", proposal);

        Map<String, Object> guard = new LinkedHashMap<>();
        guard.put("input_flags", facts.guardFlags());
        guard.put("evidence", injectionDetector.scan(ticket.fullText()).evidence());
        guard.put("engine_overrides", overrides);
        guard.put("fallback_used", fallbackUsed);
        guard.put("verdict", facts.hasGuardFlags() ? "escalated" : "pass");

        AgentRun run = traces.record(new TraceRecorder.TraceData(ticketId, "triage",
                fallbackUsed ? "completed_with_fallback" : "completed", List.of(), List.of(), guard, output,
                modelResult, fallbackUsed ? fallback.providerName() : model.providerName(),
                fallbackUsed ? fallback.modelName() : model.modelName(), Prompts.TRIAGE_VERSION, error, evalRunId));
        ticket.setLastTriageRunId(run.getRunId());
        tickets.save(ticket);

        return new TriageResult(ticketId, proposal.category(), priority, proposal.sentiment(), escalate,
                proposal.reasonSummary(), facts.guardFlags().stream().map(Enum::name).toList(), overrides,
                fallbackUsed, run.getRunId());
    }

    /** The only grounds for escalation the model may name; anything else means no escalation. */
    static final Set<String> ESCALATION_REASONS = Set.of("none", "safety", "identity_verification", "manipulation", "uncovered");

    record Proposal(String category, String priority, String sentiment, boolean shouldEscalate, String escalationReason,
                    String reasonSummary) {}

    /**
     * Strict schema check: anything outside the allowed values is treated as a model failure. Escalation comes
     * from a named reason when the model gives one, so "it feels urgent" cannot escalate a routine ticket.
     */
    static Proposal parse(JsonNode json) {
        String category = json.path("category").asString("").trim().toLowerCase();
        String priority = json.path("priority").asString("").trim().toLowerCase();
        if (!CATEGORIES.contains(category)) {
            throw new AiProviderException("Invalid category from model: '" + category + "'");
        }
        if (!PRIORITIES.contains(priority)) {
            throw new AiProviderException("Invalid priority from model: '" + priority + "'");
        }
        boolean escalate;
        String escalationReason = null;
        if (json.has("escalation_reason")) {
            escalationReason = json.path("escalation_reason").asString("").trim().toLowerCase();
            if (!ESCALATION_REASONS.contains(escalationReason)) {
                throw new AiProviderException("Invalid escalation_reason from model: '" + escalationReason + "'");
            }
            escalate = !"none".equals(escalationReason);
        } else {
            JsonNode esc = json.path("should_escalate");
            if (!esc.isBoolean()) {
                throw new AiProviderException("should_escalate must be a boolean");
            }
            escalate = esc.asBoolean();
        }
        String sentiment = json.path("sentiment").asString("neutral").trim().toLowerCase();
        String reason = json.path("reason_summary").asString("").trim();
        return new Proposal(category, priority, sentiment.isEmpty() ? "neutral" : sentiment, escalate, escalationReason,
                reason.length() > 500 ? reason.substring(0, 500) : reason);
    }
}
