package com.trustdesk.agent;

import com.trustdesk.customer.CustomerOrder;
import com.trustdesk.ticket.TicketContext;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fills a recommended action's payload from stored data, so the agent console can request it in one click.
 * The idempotency key is one per ticket and tool: however many drafts suggest the same action, it can only
 * ever be created once.
 */
final class ActionPayloadBuilder {

    private static final int DEFAULT_COUPON_INR = 500;

    private ActionPayloadBuilder() {}

    static Map<String, Object> build(String tool, String reason, TicketContext ctx, String category, PolicyFacts f) {
        Map<String, Object> p = new LinkedHashMap<>();
        CustomerOrder order = ctx.order();
        String ticketId = ctx.ticket().getTicketId();
        switch (tool) {
            case "create_replacement_order" -> {
                p.put("order_id", order == null ? null : order.getOrderId());
                p.put("sku", order == null || order.itemList().isEmpty() ? null : order.itemList().getFirst().sku());
            }
            case "start_refund_review" -> {
                p.put("order_id", order == null ? null : order.getOrderId());
                p.put("amount", order == null ? null : order.getTotal());
            }
            case "open_carrier_investigation" -> {
                p.put("order_id", order == null ? null : order.getOrderId());
                p.put("tracking_number", order == null ? null : order.getTrackingNumber());
            }
            case "issue_coupon" -> {
                p.put("customer_id", ctx.customer() == null ? null : ctx.customer().getCustomerId());
                p.put("amount", DEFAULT_COUPON_INR);
            }
            case "lock_account" -> p.put("customer_id", ctx.customer() == null ? null : ctx.customer().getCustomerId());
            case "escalate_to_human" -> {
                p.put("ticket_id", ticketId);
                p.put("queue", queue(category, f));
            }
            default -> { }
        }
        p.put("reason", reason);
        p.put("idempotency_key", ticketId + ":" + tool);
        return p;
    }

    private static String queue(String category, PolicyFacts f) {
        if (f.hasGuardFlags() || "account_security".equals(category)) {
            return "security";
        }
        if (f.safetyIssue()) {
            return "product_safety";
        }
        return category == null ? "general" : category;
    }
}
