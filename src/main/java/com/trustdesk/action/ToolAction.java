package com.trustdesk.action;

import com.trustdesk.common.JsonConverters.JsonNodeConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class ToolAction {

    public enum Status { approval_required, approved, rejected, executed, failed }

    @Id
    private String actionId;
    private String ticketId;
    private String toolName;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode payload;

    /** SHA-256 of the canonical payload; a reused idempotency key with a different payload is a conflict. */
    private String payloadHash;
    private String riskLevel;
    private boolean requiresHumanApproval;

    @Enumerated(EnumType.STRING)
    private Status status;

    private String idempotencyKey;
    private String requestedBy;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode result;

    /** Optimistic lock: two managers approving at once cannot both execute. */
    @Version
    private long version;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
