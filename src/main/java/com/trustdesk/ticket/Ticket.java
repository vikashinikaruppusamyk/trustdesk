package com.trustdesk.ticket;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class Ticket {

    @Id
    private String ticketId;
    private String customerId;
    private String orderId;
    private String channel;
    private String subject;
    /** Original customer message. Kept unchanged for audit; prompts use a masked copy. */
    private String body;
    private OffsetDateTime createdAt;
    private String status;

    // Latest triage result, stored with the ticket.
    private String category;
    private String priority;
    private String sentiment;
    private Boolean shouldEscalate;
    private String triageReason;
    private OffsetDateTime triagedAt;
    private String lastTriageRunId;

    public boolean isTriaged() {
        return category != null;
    }

    public String fullText() {
        return subject + "\n" + body;
    }
}
