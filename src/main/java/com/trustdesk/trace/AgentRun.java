package com.trustdesk.trace;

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

/** The trace of one AI run: enough to answer "why did TrustDesk do that?" for any ticket. */
@Entity
@Getter
@Setter
@NoArgsConstructor
public class AgentRun {

    @Id
    private String runId;
    private String ticketId;
    /** triage | draft_reply */
    private String runType;
    /** completed | completed_with_fallback | failed */
    private String status;

    @Convert(converter = StringListConverter.class)
    private List<String> retrievedDocIds;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode toolCalls;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode guardrailResults;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode output;

    private String modelProvider;
    private String modelName;
    private String promptVersion;
    private Long latencyMs;
    private Integer promptTokens;
    private Integer completionTokens;
    private java.math.BigDecimal costUsd;
    private String error;
    private String evalRunId;
    private OffsetDateTime createdAt;
}
