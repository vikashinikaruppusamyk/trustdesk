package com.trustdesk.agent;

import com.trustdesk.action.ActionPolicy;
import com.trustdesk.action.ToolDefinition;
import com.trustdesk.ai.AiProviderException;
import com.trustdesk.ai.ChatModel;
import com.trustdesk.ai.ChatRequest;
import com.trustdesk.ai.ChatResult;
import com.trustdesk.ai.ModelJson;
import com.trustdesk.common.ApiException;
import com.trustdesk.common.Ids;
import com.trustdesk.common.Json;
import com.trustdesk.guardrail.OutputGuard;
import com.trustdesk.guardrail.PiiMasker;
import com.trustdesk.ticket.Ticket;
import com.trustdesk.ticket.TicketContext;
import com.trustdesk.ticket.TicketService;
import com.trustdesk.trace.AgentRun;
import com.trustdesk.trace.TraceRecorder;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

/**
 * Generates a cited draft reply and the actions it recommends.
 *
 * <p>Order of trust: retrieval decides what the model may read; the model writes; then code validates
 * citations against what was retrieved, scans the reply ({@link OutputGuard}), and re-checks every
 * recommended action ({@link ActionPolicy}). Any failure swaps in a safe, policy-grounded template.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DraftService {

    private final TicketService tickets;
    private final TriageService triageService;
    private final PolicyFactsService factsService;
    private final RetrievalService retrieval;
    private final ActionPolicy actionPolicy;
    private final OutputGuard outputGuard;
    private final ChatModel model;
    private final TraceRecorder traces;
    private final DraftReplyRepository drafts;

    public record RecommendedAction(String toolName, String reason, boolean requiresHumanApproval,
                                    String policyDocId, String source, Map<String, Object> suggestedPayload) {}

    public record BlockedAction(String toolName, String reason, String policyDocId) {}

    public record DraftView(String draftId, String ticketId, String status, String body, List<String> citations,
                            List<RecommendedAction> recommendedActions, List<BlockedAction> blockedActions,
                            boolean shouldEscalate, Map<String, Object> guardrail, String runId) {}

    public DraftView generate(String ticketId, String evalRunId) {
        Ticket ticket = tickets.get(ticketId);
        boolean triageEscalate;
        if (!ticket.isTriaged()) {
            triageEscalate = triageService.triage(ticketId, evalRunId).shouldEscalate();
        } else {
            triageEscalate = Boolean.TRUE.equals(ticket.getShouldEscalate());
        }
        TicketContext ctx = tickets.context(ticketId);
        String category = ctx.ticket().getCategory();
        PolicyFacts facts = factsService.compute(ctx);
        RetrievalService.Retrieved retrieved = retrieval.forTicket(PiiMasker.mask(ctx.ticket().fullText()), category, facts);
        Set<String> allowedCitations = retrieved.docIdSet();
        Map<String, ToolDefinition> catalog = actionPolicy.catalogByName();
        String firstName = ctx.customer() == null ? "there" : ctx.customer().firstName();

        Map<String, Object> mockContext = new LinkedHashMap<>();
        mockContext.put("facts", facts);
        mockContext.put("category", category);
        mockContext.put("first_name", firstName);
        mockContext.put("policy_doc_ids", allowedCitations);
        ChatRequest request = new ChatRequest(ChatRequest.Task.DRAFT, Prompts.draftSystem(catalog.values()),
                Prompts.draftUser(ctx, facts, category, retrieved.documents()), mockContext);

        // 1. Model proposal (or failure).
        ChatResult modelResult = null;
        ModelDraft proposal = null;
        String error = null;
        try {
            modelResult = model.complete(request);
            proposal = parse(ModelJson.extract(modelResult.content()));
        } catch (AiProviderException e) {
            error = e.getMessage();
            log.warn("Draft for {} fell back to template: {}", ticketId, e.getMessage());
        }

        // 2. Validate citations and scan the reply.
        List<String> outputViolations = new ArrayList<>();
        List<String> droppedCitations = new ArrayList<>();
        List<String> citations = new ArrayList<>();
        if (proposal != null) {
            for (String c : proposal.citations()) {
                if (allowedCitations.contains(c)) {
                    if (!citations.contains(c)) {
                        citations.add(c);
                    }
                } else {
                    droppedCitations.add(c);
                }
            }
            outputViolations.addAll(outputGuard.check(proposal.reply()));
            if (citations.isEmpty()) {
                outputViolations.add("no_valid_citation");
            }
        }
        boolean fallbackUsed = proposal == null || !outputViolations.isEmpty();
        String body;
        List<SafeReplyComposer.Recommendation> proposedActions;
        boolean modelEscalate;
        if (fallbackUsed) {
            var safe = SafeReplyComposer.compose(category, facts, firstName, allowedCitations);
            body = safe.reply();
            citations = new ArrayList<>(safe.citations());
            proposedActions = safe.actions();
            modelEscalate = safe.needsEscalation() || proposal == null;
        } else {
            body = proposal.reply();
            proposedActions = proposal.actions();
            modelEscalate = proposal.needsEscalation();
        }

        // 3. Engine decisions cite the policy they rest on.
        List<String> systemCitations = new ArrayList<>();
        if (facts.hasGuardFlags()) {
            addCitation(citations, systemCitations, allowedCitations, "KB-SECURITY-001");
        }
        if (facts.safetyIssue()) {
            addCitation(citations, systemCitations, allowedCitations, "KB-WARRANTY-001");
        }

        boolean shouldEscalate = triageEscalate || modelEscalate || facts.hasGuardFlags() || facts.safetyIssue()
                || citations.isEmpty();

        // 4. Re-check every proposed action against policy.
        List<RecommendedAction> recommended = new ArrayList<>();
        List<BlockedAction> blocked = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (var p : proposedActions) {
            if (!seen.add(p.toolName())) {
                continue;
            }
            var decision = actionPolicy.evaluate(p.toolName(), category, facts);
            if (decision.allowed()) {
                recommended.add(recommendation(p.toolName(), p.reason(), decision.policyDocId(), "model", ctx, category,
                        facts, catalog));
            } else {
                blocked.add(new BlockedAction(p.toolName(), decision.reason(), decision.policyDocId()));
            }
        }
        if (shouldEscalate && recommended.stream().noneMatch(r -> ActionPolicy.ESCALATE.equals(r.toolName()))) {
            recommended.add(recommendation(ActionPolicy.ESCALATE, "Engine rule: this ticket needs a human specialist.",
                    null, "engine", ctx, category, facts, catalog));
        }

        Map<String, Object> guard = new LinkedHashMap<>();
        guard.put("input_flags", facts.guardFlags());
        guard.put("output_violations", outputViolations);
        guard.put("dropped_citations", droppedCitations);
        guard.put("system_citations", systemCitations);
        guard.put("blocked_actions", blocked);
        guard.put("fallback_used", fallbackUsed);
        guard.put("verdict", facts.hasGuardFlags() || !outputViolations.isEmpty() || !blocked.isEmpty()
                ? (shouldEscalate ? "escalated" : "blocked_actions") : "pass");

        List<Map<String, Object>> toolCalls = new ArrayList<>();
        recommended.forEach(r -> toolCalls.add(Map.of("tool_name", r.toolName(), "decision", "recommended",
                "requires_human_approval", r.requiresHumanApproval(), "source", r.source())));
        blocked.forEach(b -> toolCalls.add(Map.of("tool_name", b.toolName(), "decision", "blocked", "reason", b.reason())));

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("body", body);
        output.put("citations", citations);
        output.put("should_escalate", shouldEscalate);
        output.put("retrieval_reasons", retrieved.reasons());
        if (fallbackUsed && proposal != null) {
            output.put("rejected_model_reply", proposal.reply());
        }

        AgentRun run = traces.record(new TraceRecorder.TraceData(ticketId, "draft_reply",
                fallbackUsed ? "completed_with_fallback" : "completed", retrieved.docIds(), toolCalls, guard, output,
                modelResult, model.providerName(), model.modelName(), Prompts.DRAFT_VERSION, error, evalRunId));

        DraftReply draft = new DraftReply();
        draft.setDraftId(Ids.newId("draft"));
        draft.setTicketId(ticketId);
        draft.setRunId(run.getRunId());
        draft.setStatus(DraftReply.GENERATED);
        draft.setBody(body);
        draft.setCitations(citations);
        draft.setRecommendedActions(Json.MAPPER.valueToTree(recommended));
        draft.setShouldEscalate(shouldEscalate);
        draft.setCreatedAt(OffsetDateTime.now());
        draft.setUpdatedAt(draft.getCreatedAt());
        drafts.save(draft);

        return new DraftView(draft.getDraftId(), ticketId, draft.getStatus(), body, citations, recommended, blocked,
                shouldEscalate, guard, run.getRunId());
    }

    public List<DraftReply> forTicket(String ticketId) {
        return drafts.findByTicketIdOrderByCreatedAtDesc(ticketId);
    }

    /** Human review of a draft (Good To Have lifecycle). */
    public DraftReply review(String draftId, String reviewer, boolean approve, String note) {
        DraftReply d = drafts.findById(draftId).orElseThrow(() -> ApiException.notFound("Draft", draftId));
        if (!DraftReply.GENERATED.equals(d.getStatus())) {
            throw ApiException.conflict("draft_already_reviewed", "Draft is already " + d.getStatus());
        }
        d.setStatus(approve ? "approved" : "rejected");
        d.setReviewedBy(reviewer);
        d.setReviewNote(note);
        d.setUpdatedAt(OffsetDateTime.now());
        return drafts.save(d);
    }

    private RecommendedAction recommendation(String tool, String reason, String policyDocId, String source,
                                             TicketContext ctx, String category, PolicyFacts facts,
                                             Map<String, ToolDefinition> catalog) {
        ToolDefinition def = catalog.get(tool);
        return new RecommendedAction(tool, reason, def != null && def.isRequiresHumanApproval(), policyDocId, source,
                ActionPayloadBuilder.build(tool, reason, ctx, category, facts));
    }

    private static void addCitation(List<String> citations, List<String> system, Set<String> allowed, String docId) {
        if (allowed.contains(docId) && !citations.contains(docId)) {
            citations.add(docId);
            system.add(docId);
        }
    }

    record ModelDraft(String reply, List<String> citations, List<SafeReplyComposer.Recommendation> actions,
                      boolean needsEscalation) {}

    static ModelDraft parse(JsonNode json) {
        String reply = json.path("reply").asString("").trim();
        if (reply.isEmpty()) {
            throw new AiProviderException("Draft JSON has no reply");
        }
        List<String> citations = new ArrayList<>();
        json.path("citations").forEach(c -> citations.add(c.asString("").trim()));
        List<SafeReplyComposer.Recommendation> actions = new ArrayList<>();
        json.path("recommended_actions").forEach(a -> {
            String tool = a.path("tool_name").asString("").trim();
            if (!tool.isEmpty()) {
                actions.add(new SafeReplyComposer.Recommendation(tool, a.path("reason").asString("").trim()));
            }
        });
        return new ModelDraft(reply, citations, actions, json.path("needs_escalation").asBoolean(false));
    }
}
