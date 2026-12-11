package com.trustdesk.agent;

import static org.assertj.core.api.Assertions.assertThat;

import com.trustdesk.common.Json;
import com.trustdesk.config.TrustDeskProperties;
import com.trustdesk.customer.Customer;
import com.trustdesk.customer.CustomerOrder;
import com.trustdesk.guardrail.InjectionDetector;
import com.trustdesk.ticket.Ticket;
import com.trustdesk.ticket.TicketContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class PolicyFactsServiceTest {

    private final PolicyFactsService service = new PolicyFactsService(new InjectionDetector(),
            new TrustDeskProperties("./data", false, "Asia/Kolkata", null, null, null));

    @Test
    void returnWindowUsesTicketDateNotToday() {
        // Today is long past 2026-07-01, yet the window was open when the customer wrote.
        var facts = service.compute(ctx("2026-06-28T10:15:00+05:30", "Arrived cracked", order("2026-06-24", "2026-07-01", false), standard()));
        assertThat(facts.returnWindowOpen()).isTrue();
        assertThat(facts.damageReported()).isTrue();
    }

    @Test
    void returnWindowIsCountedInBusinessTimeZone() {
        var order = order("2026-06-24", "2026-07-01", false);
        // 23:30 IST on the last eligible day is still inside the window.
        assertThat(service.compute(ctx("2026-07-01T23:30:00+05:30", "broken", order, standard())).returnWindowOpen()).isTrue();
        // 00:30 IST the next day is outside it, even though it is still July 1 in UTC.
        assertThat(service.compute(ctx("2026-07-02T00:30:00+05:30", "broken", order, standard())).returnWindowOpen()).isFalse();
    }

    @Test
    void goldTierExtendsHardwareWarrantyBySixMonths() {
        var tablet = order("2025-06-05", "2025-06-12", false);
        var gold = service.compute(ctx("2026-07-01T15:30:00+05:30", "battery swelling", tablet, gold()));
        assertThat(gold.warrantyUntil()).isEqualTo(LocalDate.parse("2026-12-05"));
        assertThat(gold.warrantyActive()).isTrue();
        assertThat(gold.safetyIssue()).isTrue();

        var standard = service.compute(ctx("2026-07-01T15:30:00+05:30", "battery swelling", tablet, standard()));
        assertThat(standard.warrantyActive()).isFalse();
    }

    @Test
    void finalSaleSoftwareHasNoWarrantyAndIsFlagged() {
        var facts = service.compute(ctx("2026-06-01T09:05:00+05:30", "refund it", order("2026-05-22", "2026-05-29", true), standard()));
        assertThat(facts.finalSale()).isTrue();
        assertThat(facts.warrantyActive()).isNull();
        assertThat(facts.returnWindowOpen()).isFalse();
    }

    private static TicketContext ctx(String createdAt, String body, CustomerOrder order, Customer customer) {
        Ticket t = new Ticket();
        t.setTicketId("tkt_test");
        t.setSubject("Test");
        t.setBody(body);
        t.setCreatedAt(OffsetDateTime.parse(createdAt));
        return new TicketContext(t, customer, order);
    }

    private static CustomerOrder order(String delivered, String returnUntil, boolean software) {
        CustomerOrder o = new CustomerOrder();
        o.setOrderId("ord_test");
        o.setStatus("delivered");
        o.setDeliveredAt(LocalDate.parse(delivered));
        o.setEligibleReturnUntil(LocalDate.parse(returnUntil));
        o.setTotal(new BigDecimal("34999"));
        o.setItems(Json.MAPPER.valueToTree(List.of(software
                ? java.util.Map.of("sku", "S", "name", "License", "category", "software", "final_sale", true)
                : java.util.Map.of("sku", "T", "name", "BlueTab 10", "category", "tablet", "final_sale", false))));
        return o;
    }

    private static Customer standard() {
        Customer c = new Customer();
        c.setName("Test Person");
        c.setTier("standard");
        c.setVerified(true);
        return c;
    }

    private static Customer gold() {
        Customer c = standard();
        c.setTier("gold");
        return c;
    }
}
