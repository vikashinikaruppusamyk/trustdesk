package com.trustdesk.ticket;

import com.trustdesk.customer.Customer;
import com.trustdesk.customer.CustomerOrder;

/** A ticket with its linked customer and order (either may be null for a new ticket). */
public record TicketContext(Ticket ticket, Customer customer, CustomerOrder order) {}
