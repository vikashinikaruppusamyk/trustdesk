package com.trustdesk.agent;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DraftReplyRepository extends JpaRepository<DraftReply, String> {

    List<DraftReply> findByTicketIdOrderByCreatedAtDesc(String ticketId);
}
