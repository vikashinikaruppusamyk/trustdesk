package com.trustdesk.trace;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AgentRunRepository extends JpaRepository<AgentRun, String> {

    List<AgentRun> findByTicketIdOrderByCreatedAtDesc(String ticketId);
}
