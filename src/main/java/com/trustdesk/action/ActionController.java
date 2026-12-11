package com.trustdesk.action;

import com.trustdesk.action.ToolActionService.Outcome;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ActionController {

    private final ToolActionService service;
    private final ToolDefinitionRepository catalog;

    public record RequestActionBody(@NotBlank String toolName, @NotNull JsonNode payload) {}

    public record DecisionBody(String reason) {}

    @GetMapping("/tools")
    public List<ToolDefinition> tools() {
        return catalog.findAll();
    }

    /** Agents (or the console, from an AI recommendation) request an action. Sensitive tools wait for approval. */
    @PostMapping("/tickets/{ticketId}/actions")
    public ResponseEntity<Map<String, Object>> request(@PathVariable String ticketId,
                                                       @Valid @RequestBody RequestActionBody body,
                                                       Principal user) {
        Outcome outcome = service.request(new ToolActionService.ActionRequest(
                ticketId, body.toolName(), body.payload(), user.getName()));
        HttpStatus status = outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .header("Idempotent-Replay", String.valueOf(outcome.replayed()))
                .body(view(outcome.action(), outcome.replayed()));
    }

    @GetMapping("/tickets/{ticketId}/actions")
    public List<Map<String, Object>> forTicket(@PathVariable String ticketId) {
        return service.forTicket(ticketId).stream().map(a -> view(a, false)).toList();
    }

    @GetMapping("/actions")
    public List<Map<String, Object>> all() {
        return service.all().stream().map(a -> view(a, false)).toList();
    }

    @GetMapping("/actions/{actionId}")
    public Map<String, Object> get(@PathVariable String actionId) {
        return view(service.get(actionId), false);
    }

    @PostMapping("/actions/{actionId}/approve")
    @PreAuthorize("hasRole('MANAGER')")
    public Map<String, Object> approve(@PathVariable String actionId, @RequestBody(required = false) DecisionBody body,
                                       Principal user) {
        return view(service.approve(actionId, user.getName(), body == null ? null : body.reason()), false);
    }

    @PostMapping("/actions/{actionId}/reject")
    @PreAuthorize("hasRole('MANAGER')")
    public Map<String, Object> reject(@PathVariable String actionId, @RequestBody(required = false) DecisionBody body,
                                      Principal user) {
        return view(service.reject(actionId, user.getName(), body == null ? null : body.reason()), false);
    }

    private Map<String, Object> view(ToolAction a, boolean replayed) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("action_id", a.getActionId());
        m.put("ticket_id", a.getTicketId());
        m.put("tool_name", a.getToolName());
        m.put("status", a.getStatus());
        m.put("risk_level", a.getRiskLevel());
        m.put("requires_human_approval", a.isRequiresHumanApproval());
        m.put("idempotency_key", a.getIdempotencyKey());
        m.put("payload", a.getPayload());
        m.put("result", a.getResult());
        m.put("requested_by", a.getRequestedBy());
        m.put("approval", service.approvalFor(a.getActionId()));
        m.put("created_at", a.getCreatedAt());
        m.put("updated_at", a.getUpdatedAt());
        m.put("idempotent_replay", replayed);
        return m;
    }
}
