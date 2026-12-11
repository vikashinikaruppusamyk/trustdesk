package com.trustdesk.ticket;

import com.trustdesk.customer.Customer;
import com.trustdesk.customer.CustomerOrder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tickets")
@RequiredArgsConstructor
public class TicketController {

    private final TicketService tickets;

    public record CreateTicketBody(String customerId, String orderId, String channel,
                                   @NotBlank @Size(max = 300) String subject,
                                   @NotBlank @Size(max = 10_000) String body) {}

    @GetMapping
    public List<Ticket> list() {
        return tickets.list();
    }

    @GetMapping("/{ticketId}")
    public Ticket get(@PathVariable String ticketId) {
        return tickets.get(ticketId);
    }

    /** Ticket plus linked customer and order, as the agent console shows it. */
    @GetMapping("/{ticketId}/context")
    public Map<String, Object> context(@PathVariable String ticketId) {
        TicketContext ctx = tickets.context(ticketId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ticket", ctx.ticket());
        body.put("customer", customerView(ctx.customer()));
        body.put("order", orderView(ctx.order()));
        return body;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Ticket create(@Valid @RequestBody CreateTicketBody body) {
        return tickets.create(new TicketService.CreateTicket(body.customerId(), body.orderId(), body.channel(),
                body.subject(), body.body()));
    }

    private static Map<String, Object> customerView(Customer c) {
        if (c == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("customer_id", c.getCustomerId());
        m.put("name", c.getName());
        m.put("email", c.getEmail());
        m.put("tier", c.getTier());
        m.put("country", c.getCountry());
        m.put("verified", c.isVerified());
        m.put("tags", c.getTags());
        m.put("created_at", c.getCreatedAt());
        return m;
    }

    private static Map<String, Object> orderView(CustomerOrder o) {
        if (o == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("order_id", o.getOrderId());
        m.put("status", o.getStatus());
        m.put("placed_at", o.getPlacedAt());
        m.put("delivered_at", o.getDeliveredAt());
        m.put("eligible_return_until", o.getEligibleReturnUntil());
        m.put("total", o.getTotal());
        m.put("currency", o.getCurrency());
        m.put("payment_status", o.getPaymentStatus());
        m.put("tracking_number", o.getTrackingNumber());
        m.put("items", o.itemList());
        return m;
    }
}
