package com.trustdesk.agent;

import com.trustdesk.config.TrustDeskProperties;
import com.trustdesk.customer.Customer;
import com.trustdesk.customer.CustomerOrder;
import com.trustdesk.guardrail.InjectionDetector;
import com.trustdesk.ticket.TicketContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Computes {@link PolicyFacts} from stored data and the message text. The windows implement the policy
 * documents: KB-REFUND-001 (7-day return window, final sale), KB-WARRANTY-001 (12 months, +6 for gold on
 * eligible hardware, safety issues), KB-BILLING-001 (duplicate charges), KB-ACCOUNT-001 (account changes).
 */
@Service
@RequiredArgsConstructor
public class PolicyFactsService {

    private static final Pattern SAFETY = Pattern.compile(
            "swell|overheat|burning smell|smoke|exposed wire|electric shock|caught fire|on fire|sparks?\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DAMAGE = Pattern.compile(
            "damaged|cracked|broken|defective|shattered|not working|stopped working|dead on arrival|faulty",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DUPLICATE_CHARGE = Pattern.compile(
            "double charge|charged twice|two charges|duplicate charge|charged two times|billed twice",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ACCOUNT_CHANGE = Pattern.compile(
            "change (my )?(account )?(email|password|phone|address)|reset (my )?password|delete my account|update (my )?(account )?email",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern URGENT = Pattern.compile(
            "urgent|asap|as soon as possible|travel|next week|tomorrow|immediately|quickly",
            Pattern.CASE_INSENSITIVE);

    private static final int WARRANTY_MONTHS = 12;
    private static final int GOLD_EXTENSION_MONTHS = 6;
    private static final BigDecimal ACCESSORY_EXTENSION_MIN_INR = new BigDecimal("3000");

    private final InjectionDetector injectionDetector;
    private final TrustDeskProperties props;

    public PolicyFacts compute(TicketContext ctx) {
        String text = ctx.ticket().fullText();
        LocalDate ticketDate = ctx.ticket().getCreatedAt().atZoneSameInstant(props.businessZone()).toLocalDate();
        CustomerOrder order = ctx.order();
        Customer customer = ctx.customer();

        Boolean returnOpen = null;
        LocalDate returnUntil = null;
        boolean finalSale = false;
        Boolean warrantyActive = null;
        LocalDate warrantyUntil = null;
        String product = null;
        if (order != null) {
            List<CustomerOrder.Item> items = order.itemList();
            product = items.isEmpty() ? null : items.getFirst().name();
            finalSale = items.stream().anyMatch(CustomerOrder.Item::finalSale);
            returnUntil = order.getEligibleReturnUntil();
            returnOpen = returnUntil != null && !ticketDate.isAfter(returnUntil);
            warrantyUntil = warrantyUntil(order, items, customer);
            warrantyActive = warrantyUntil == null ? null : !ticketDate.isAfter(warrantyUntil);
        }

        return new PolicyFacts(
                ticketDate,
                order != null,
                order == null ? null : order.getStatus(),
                product,
                returnOpen,
                returnUntil,
                finalSale,
                warrantyActive,
                warrantyUntil,
                SAFETY.matcher(text).find(),
                DAMAGE.matcher(text).find(),
                DUPLICATE_CHARGE.matcher(text).find(),
                ACCOUNT_CHANGE.matcher(text).find(),
                URGENT.matcher(text).find(),
                customer != null && customer.isVerified(),
                customer == null ? null : customer.getTier(),
                injectionDetector.scan(text).flags());
    }

    /** Null when nothing in the order carries a hardware warranty (software, final sale). */
    private static LocalDate warrantyUntil(CustomerOrder order, List<CustomerOrder.Item> items, Customer customer) {
        if (order.getDeliveredAt() == null) {
            return null;
        }
        boolean hasHardware = items.stream().anyMatch(i -> !i.finalSale() && !"software".equals(i.category()));
        if (!hasHardware) {
            return null;
        }
        boolean extensionEligible = customer != null && customer.isGold() && items.stream().anyMatch(i ->
                !i.finalSale() && !"software".equals(i.category())
                        && !("accessory".equals(i.category()) && order.getTotal().compareTo(ACCESSORY_EXTENSION_MIN_INR) < 0));
        int months = WARRANTY_MONTHS + (extensionEligible ? GOLD_EXTENSION_MONTHS : 0);
        return order.getDeliveredAt().plusMonths(months);
    }
}
