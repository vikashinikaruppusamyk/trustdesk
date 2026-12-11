package com.trustdesk.agent;

import com.trustdesk.common.JsonConverters.JsonNodeConverter;
import com.trustdesk.common.JsonConverters.StringListConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class DraftReply {

    /** generated -> approved | rejected */
    public static final String GENERATED = "generated";

    @Id
    private String draftId;
    private String ticketId;
    private String runId;
    private String status;
    private String body;

    @Convert(converter = StringListConverter.class)
    private List<String> citations;

    /** [{tool_name, reason, requires_human_approval, policy_doc_id, suggested_payload}] */
    @Convert(converter = JsonNodeConverter.class)
    private JsonNode recommendedActions;

    private boolean shouldEscalate;
    private String reviewedBy;
    private String reviewNote;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
