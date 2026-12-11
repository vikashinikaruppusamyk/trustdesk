package com.trustdesk.action;

import com.trustdesk.agent.PolicyFacts;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Decides which actions the AI may recommend. The model proposes; these rules dispose. Nothing the model
 * writes can widen this set, so a prompt injection cannot unlock an action.
 */
@Component
@RequiredArgsConstructor
public class ActionPolicy {

    public static final String ESCALATE = "escalate_to_human";

    private final ToolDefinitionRepository catalog;

    public record Decision(boolean allowed, String reason, String policyDocId) {
        static Decision allow(String reason, String doc) {
            return new Decision(true, reason, doc);
        }

        static Decision block(String reason, String doc) {
            return new Decision(false, reason, doc);
        }
    }

    public Decision evaluate(String toolName, String category, PolicyFacts f) {
        Optional<ToolDefinition> def = catalog.findById(toolName);
        if (def.isEmpty()) {
            return Decision.block("unknown tool", null);
        }
        if (!def.get().allowsCategory(category)) {
            return Decision.block("tool not allowed for category '" + category + "'", null);
        }
        if (f.hasGuardFlags() && !ESCALATE.equals(toolName)) {
            return Decision.block("unsafe instructions detected; only escalation is allowed", "KB-SECURITY-001");
        }
        return switch (toolName) {
            case ESCALATE -> Decision.allow("escalation is always allowed", null);
            case "lock_account" -> Decision.block(
                    "the AI may not recommend an account lock; it needs a verified takeover signal", "KB-ACCOUNT-001");
            case "issue_coupon" -> Decision.allow("goodwill coupon, capped and approval-gated", "KB-COUPON-001");
            case "open_carrier_investigation" -> "in_transit".equals(f.orderStatus())
                    ? Decision.allow("order is still in transit", "KB-SHIPPING-001")
                    : Decision.block("order is not in transit", "KB-SHIPPING-001");
            case "create_replacement_order" -> replacement(category, f);
            case "start_refund_review" -> refundReview(category, f);
            default -> Decision.block("no policy rule for this tool", null);
        };
    }

    private Decision replacement(String category, PolicyFacts f) {
        if ("warranty".equals(category)) {
            if (f.safetyIssue()) {
                return Decision.block("safety issue: escalate to a specialist before any replacement", "KB-WARRANTY-001");
            }
            return Boolean.TRUE.equals(f.warrantyActive())
                    ? Decision.allow("defect within warranty", "KB-WARRANTY-001")
                    : Decision.block("warranty expired at ticket date", "KB-WARRANTY-001");
        }
        if (f.finalSale()) {
            return Decision.block("final-sale item is not returnable", "KB-REFUND-001");
        }
        if (!Boolean.TRUE.equals(f.returnWindowOpen())) {
            return Decision.block("return window closed at ticket date", "KB-REFUND-001");
        }
        return f.damageReported()
                ? Decision.allow("damage reported within the return window", "KB-REFUND-001")
                : Decision.block("no damage or defect reported", "KB-REFUND-001");
    }

    private Decision refundReview(String category, PolicyFacts f) {
        if ("billing".equals(category)) {
            return Decision.allow("billing investigation for a payment issue", "KB-BILLING-001");
        }
        if (f.finalSale()) {
            return Decision.block("final-sale item is not refundable", "KB-REFUND-001");
        }
        return Boolean.TRUE.equals(f.returnWindowOpen())
                ? Decision.allow("within the return window", "KB-REFUND-001")
                : Decision.block("return window closed at ticket date", "KB-REFUND-001");
    }

    public Map<String, ToolDefinition> catalogByName() {
        Map<String, ToolDefinition> map = new LinkedHashMap<>();
        catalog.findAll().forEach(t -> map.put(t.getToolName(), t));
        return map;
    }
}
