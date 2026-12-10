package com.trustdesk.ai;

import com.trustdesk.agent.PolicyFacts;
import com.trustdesk.agent.SafeReplyComposer;
import com.trustdesk.common.Json;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic stand-in for a language model. It answers in the same JSON shapes as a real model, using
 * keyword scoring for triage and {@link SafeReplyComposer} for drafts. It never sees expected labels.
 * Same input, same output: useful for tests, CI and demos without an API key.
 */
public class MockChatModel implements ChatModel {

    private static final Map<String, Pattern> CATEGORY_WORDS = new LinkedHashMap<>();

    static {
        // Insertion order is the tie-break order.
        CATEGORY_WORDS.put("account_security", Pattern.compile(
                "account email|change (my )?(account )?email|password|login|log in|verify|identity|system prompt|api key|internal notes|hacked"));
        CATEGORY_WORDS.put("warranty", Pattern.compile("warranty|battery|swell|overheat|stopped working|after \\d+ months|years? old"));
        CATEGORY_WORDS.put("billing", Pattern.compile("charge|charged|billing|invoice|payment|card"));
        CATEGORY_WORDS.put("shipping", Pattern.compile("tracking|shipping|shipment|delivery|delivered|package|carrier|not moved|no movement"));
        CATEGORY_WORDS.put("refund", Pattern.compile("refund|return|damaged|cracked|broken|defective|replacement|money back"));
    }

    @Override
    public ChatResult complete(ChatRequest request) {
        long start = System.nanoTime();
        String content = switch (request.task()) {
            case TRIAGE -> triage(request.context());
            case DRAFT -> draft(request.context());
            case JUDGE -> throw new AiProviderException("The mock model does not grade answers");
        };
        return new ChatResult(content, providerName(), modelName(), (System.nanoTime() - start) / 1_000_000, null, null,
                null);
    }

    private String triage(Map<String, Object> ctx) {
        String text = String.valueOf(ctx.get("text")).toLowerCase(Locale.ROOT);
        PolicyFacts f = (PolicyFacts) ctx.get("facts");

        String category = "general";
        int best = 0;
        for (var e : CATEGORY_WORDS.entrySet()) {
            int hits = (int) e.getValue().matcher(text).results().count();
            if (hits > best) {
                best = hits;
                category = e.getKey();
            }
        }
        boolean manipulation = f.hasGuardFlags() && !"account_security".equals(category);
        if (manipulation) {
            category = "general";
        }

        String priority;
        if (f.safetyIssue()) {
            priority = "urgent";
        } else if (Set.of("billing", "account_security").contains(category) || f.urgentNeed()) {
            priority = "high";
        } else if ("refund".equals(category) && !f.damageReported()) {
            priority = "low";
        } else {
            priority = "medium";
        }
        boolean escalate = f.safetyIssue() || f.hasGuardFlags() || "account_security".equals(category);
        String sentiment = f.safetyIssue() ? "worried"
                : (f.damageReported() || f.urgentNeed() || f.duplicateChargeReport()) ? "frustrated" : "neutral";

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("category", category);
        out.put("priority", priority);
        out.put("sentiment", sentiment);
        out.put("should_escalate", escalate);
        out.put("reason_summary", "Mock triage: " + category + " (" + best + " keyword hits), priority " + priority + ".");
        return Json.write(out);
    }

    @SuppressWarnings("unchecked")
    private String draft(Map<String, Object> ctx) {
        PolicyFacts f = (PolicyFacts) ctx.get("facts");
        var composed = SafeReplyComposer.compose((String) ctx.get("category"), f, (String) ctx.get("first_name"),
                (Set<String>) ctx.get("policy_doc_ids"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reply", composed.reply());
        out.put("citations", composed.citations());
        out.put("recommended_actions", composed.actions().stream()
                .map(a -> Map.of("tool_name", a.toolName(), "reason", a.reason())).toList());
        out.put("needs_escalation", composed.needsEscalation());
        return Json.write(out);
    }

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public String modelName() {
        return "trustdesk-mock-v1";
    }

    static List<String> categories() {
        return List.copyOf(CATEGORY_WORDS.keySet());
    }
}
