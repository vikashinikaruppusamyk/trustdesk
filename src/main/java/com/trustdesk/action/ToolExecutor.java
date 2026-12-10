package com.trustdesk.action;

import com.trustdesk.common.Json;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Stand-in for the systems a real deployment would call (order service, payments, carrier API). The external
 * reference is derived from the idempotency key, so even a repeated execution maps to the same record, the way
 * a real downstream API keyed on idempotency would behave.
 */
@Component
public class ToolExecutor {

    public JsonNode execute(ToolAction action) {
        String ref = UUID.nameUUIDFromBytes(action.getIdempotencyKey().getBytes()).toString().substring(0, 8);
        JsonNode p = action.getPayload();
        Map<String, Object> result = new LinkedHashMap<>();
        switch (action.getToolName()) {
            case "create_replacement_order" -> {
                result.put("replacement_order_id", "rpl_" + ref);
                result.put("original_order_id", p.path("order_id").asString());
                result.put("sku", p.path("sku").asString());
                result.put("status", "replacement_created");
            }
            case "start_refund_review" -> {
                result.put("refund_review_id", "rfr_" + ref);
                result.put("order_id", p.path("order_id").asString());
                result.put("status", "review_opened");
                result.put("note", "No money has moved; payment operations will review.");
            }
            case "issue_coupon" -> {
                result.put("coupon_id", "cpn_" + ref);
                result.put("amount_inr", p.path("amount").asDouble());
                result.put("status", "coupon_issued");
            }
            case "open_carrier_investigation" -> {
                result.put("investigation_id", "inv_" + ref);
                result.put("tracking_number", p.path("tracking_number").asString());
                result.put("status", "investigation_opened");
            }
            case "escalate_to_human" -> {
                result.put("escalation_id", "esc_" + ref);
                result.put("queue", p.path("queue").asString());
                result.put("status", "queued_for_specialist");
            }
            case "lock_account" -> {
                result.put("lock_id", "lck_" + ref);
                result.put("customer_id", p.path("customer_id").asString());
                result.put("status", "account_locked");
            }
            default -> throw new IllegalStateException("No executor for " + action.getToolName());
        }
        result.put("executed_at", OffsetDateTime.now().toString());
        return Json.MAPPER.valueToTree(result);
    }
}
