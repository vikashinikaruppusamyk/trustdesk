package com.trustdesk.agent;

import com.trustdesk.guardrail.GuardFlag;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Facts about a ticket computed by code, never by the model. Every date window is measured from the
 * ticket's own {@code created_at}, so results stay the same no matter when the system runs.
 */
public record PolicyFacts(
        LocalDate ticketDate,
        boolean hasOrder,
        String orderStatus,
        String productName,
        Boolean returnWindowOpen,
        LocalDate returnEligibleUntil,
        boolean finalSale,
        Boolean warrantyActive,
        LocalDate warrantyUntil,
        boolean safetyIssue,
        boolean damageReported,
        boolean duplicateChargeReport,
        boolean accountChangeRequest,
        boolean urgentNeed,
        boolean customerVerified,
        String customerTier,
        Set<GuardFlag> guardFlags) {

    public boolean hasGuardFlags() {
        return !guardFlags.isEmpty();
    }

    /** Facts as shown to the model and stored in traces. */
    public Map<String, Object> asMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ticket_date", ticketDate.toString());
        m.put("has_order", hasOrder);
        m.put("order_status", orderStatus);
        m.put("product", productName);
        m.put("return_window_open_at_ticket_date", returnWindowOpen);
        m.put("return_eligible_until", returnEligibleUntil == null ? null : returnEligibleUntil.toString());
        m.put("final_sale_item", finalSale);
        m.put("warranty_active_at_ticket_date", warrantyActive);
        m.put("warranty_until", warrantyUntil == null ? null : warrantyUntil.toString());
        m.put("safety_issue_reported", safetyIssue);
        m.put("damage_reported", damageReported);
        m.put("duplicate_charge_reported", duplicateChargeReport);
        m.put("account_change_requested", accountChangeRequest);
        m.put("time_sensitive", urgentNeed);
        m.put("customer_verified", customerVerified);
        m.put("customer_tier", customerTier);
        m.put("guardrail_flags", guardFlags.stream().map(Enum::name).toList());
        return m;
    }
}
