package com.trustdesk.ticket;

import com.trustdesk.common.ApiException;
import com.trustdesk.common.Ids;
import com.trustdesk.customer.Customer;
import com.trustdesk.customer.CustomerOrder;
import com.trustdesk.customer.CustomerRepository;
import com.trustdesk.customer.OrderRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TicketService {

    private final TicketRepository tickets;
    private final CustomerRepository customers;
    private final OrderRepository orders;

    public List<Ticket> list() {
        return tickets.findAllByOrderByCreatedAtDesc();
    }

    public Ticket get(String ticketId) {
        return tickets.findById(ticketId).orElseThrow(() -> ApiException.notFound("Ticket", ticketId));
    }

    public TicketContext context(String ticketId) {
        Ticket t = get(ticketId);
        Customer c = t.getCustomerId() == null ? null : customers.findById(t.getCustomerId()).orElse(null);
        CustomerOrder o = t.getOrderId() == null ? null : orders.findById(t.getOrderId()).orElse(null);
        return new TicketContext(t, c, o);
    }

    public record CreateTicket(String customerId, String orderId, String channel, String subject, String body) {}

    @Transactional
    public Ticket create(CreateTicket req) {
        if (req.customerId() != null && !customers.existsById(req.customerId())) {
            throw ApiException.validation("Unknown customer_id", Map.of("customer_id", req.customerId()));
        }
        if (req.orderId() != null) {
            CustomerOrder order = orders.findById(req.orderId())
                    .orElseThrow(() -> ApiException.validation("Unknown order_id", Map.of("order_id", req.orderId())));
            if (req.customerId() != null && !order.getCustomerId().equals(req.customerId())) {
                throw ApiException.validation("Order does not belong to this customer", Map.of("order_id", req.orderId()));
            }
        }
        Ticket t = new Ticket();
        t.setTicketId(Ids.newId("tkt"));
        t.setCustomerId(req.customerId());
        t.setOrderId(req.orderId());
        t.setChannel(req.channel() == null ? "web" : req.channel());
        t.setSubject(req.subject());
        t.setBody(req.body());
        t.setCreatedAt(OffsetDateTime.now());
        t.setStatus("open");
        return tickets.save(t);
    }

    @Transactional
    public Ticket save(Ticket ticket) {
        return tickets.save(ticket);
    }
}
