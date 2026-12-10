package com.trustdesk.action;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ToolActionRepository extends JpaRepository<ToolAction, String> {

    Optional<ToolAction> findByIdempotencyKey(String idempotencyKey);

    List<ToolAction> findByTicketIdOrderByCreatedAtDesc(String ticketId);

    List<ToolAction> findAllByOrderByCreatedAtDesc();
}
