package com.trustdesk.trace;

import com.trustdesk.common.ApiException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TraceController {

    private final AgentRunRepository runs;

    @GetMapping("/runs/{runId}")
    public AgentRun get(@PathVariable String runId) {
        return runs.findById(runId).orElseThrow(() -> ApiException.notFound("Run", runId));
    }

    @GetMapping("/tickets/{ticketId}/runs")
    public List<AgentRun> forTicket(@PathVariable String ticketId) {
        return runs.findByTicketIdOrderByCreatedAtDesc(ticketId);
    }
}
