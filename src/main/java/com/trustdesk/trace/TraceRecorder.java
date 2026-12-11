package com.trustdesk.trace;

import com.trustdesk.ai.ChatResult;
import com.trustdesk.common.Ids;
import com.trustdesk.common.Json;
import java.time.OffsetDateTime;
import java.util.List;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TraceRecorder {

    private final AgentRunRepository runs;
    private final MeterRegistry registry;

    public record TraceData(String ticketId, String runType, String status, List<String> retrievedDocIds,
                            Object toolCalls, Object guardrailResults, Object output, ChatResult modelResult,
                            String providerName, String modelName, String promptVersion, String error,
                            String evalRunId) {}

    public AgentRun record(TraceData d) {
        AgentRun run = new AgentRun();
        run.setRunId(Ids.newId("run"));
        run.setTicketId(d.ticketId());
        run.setRunType(d.runType());
        run.setStatus(d.status());
        run.setRetrievedDocIds(d.retrievedDocIds() == null ? List.of() : d.retrievedDocIds());
        run.setToolCalls(Json.MAPPER.valueToTree(d.toolCalls() == null ? List.of() : d.toolCalls()));
        run.setGuardrailResults(Json.MAPPER.valueToTree(d.guardrailResults()));
        run.setOutput(d.output() == null ? null : Json.MAPPER.valueToTree(d.output()));
        ChatResult r = d.modelResult();
        run.setModelProvider(r != null ? r.provider() : d.providerName());
        run.setModelName(r != null ? r.model() : d.modelName());
        run.setPromptVersion(d.promptVersion());
        run.setLatencyMs(r == null ? null : r.latencyMs());
        run.setPromptTokens(r == null ? null : r.promptTokens());
        run.setCompletionTokens(r == null ? null : r.completionTokens());
        run.setCostUsd(r == null ? null : r.costUsd());
        run.setError(d.error());
        run.setEvalRunId(d.evalRunId());
        run.setCreatedAt(OffsetDateTime.now());
        registry.counter("trustdesk.agent.runs", "run_type", d.runType(), "status", d.status()).increment();
        return runs.save(run);
    }
}
