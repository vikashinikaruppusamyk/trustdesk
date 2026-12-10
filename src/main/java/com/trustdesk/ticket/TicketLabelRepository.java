package com.trustdesk.ticket;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketLabelRepository extends JpaRepository<TicketLabel, String> {}
