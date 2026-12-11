package com.trustdesk.action;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A human decision on a tool action. The table allows one decision per action. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class Approval {

    @Id
    private String approvalId;
    private String actionId;
    private String reviewerId;
    private String decision;
    private String reason;
    private OffsetDateTime createdAt;
}
