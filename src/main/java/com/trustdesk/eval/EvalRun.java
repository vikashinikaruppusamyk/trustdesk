package com.trustdesk.eval;

import com.trustdesk.common.JsonConverters.JsonNodeConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.OffsetDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.JsonNode;

@Entity
@Getter
@Setter
@NoArgsConstructor
public class EvalRun {

    public static final String RUNNING = "running";
    public static final String COMPLETED = "completed";
    public static final String FAILED = "failed";

    @Id
    private String evalRunId;
    private String status;
    private String provider;
    private String model;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;
    private int totalCases;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode metrics;

    @Convert(converter = JsonNodeConverter.class)
    private JsonNode caseResults;

    private String error;
}
