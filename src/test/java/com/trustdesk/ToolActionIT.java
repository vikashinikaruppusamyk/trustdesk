package com.trustdesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.trustdesk.action.ToolAction;
import com.trustdesk.action.ToolActionRepository;
import com.trustdesk.action.ToolActionService;
import com.trustdesk.agent.TriageService;
import com.trustdesk.common.Json;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

class ToolActionIT extends IntegrationTest {

    @Autowired
    TriageService triage;
    @Autowired
    ToolActionService actions;
    @Autowired
    ToolActionRepository actionRepo;

    @BeforeEach
    void triageTicket() {
        triage.triage("tkt_9001", null);
    }

    @Test
    void sensitiveActionWaitsForManagerApprovalAndRunsOnce() throws Exception {
        String key = "test-" + UUID.randomUUID();
        String body = body("create_replacement_order", key, "Damaged on arrival");

        String created = mvc.perform(post("/api/tickets/tkt_9001/actions").header("Authorization", AGENT)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("approval_required"))
                .andExpect(jsonPath("$.result").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = Json.tree(created).path("action_id").asString();

        // Retry with the same key: same action, no duplicate.
        mvc.perform(post("/api/tickets/tkt_9001/actions").header("Authorization", AGENT)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replay", "true"))
                .andExpect(jsonPath("$.action_id").value(id));

        // Same key, different payload: conflict.
        mvc.perform(post("/api/tickets/tkt_9001/actions").header("Authorization", AGENT)
                        .contentType(MediaType.APPLICATION_JSON).content(body("create_replacement_order", key, "Other reason")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("idempotency_conflict"));

        // Agents cannot approve; managers can, once.
        mvc.perform(post("/api/actions/" + id + "/approve").header("Authorization", AGENT)).andExpect(status().isForbidden());
        mvc.perform(post("/api/actions/" + id + "/approve").header("Authorization", MANAGER)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"photo checked\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("executed"))
                .andExpect(jsonPath("$.approval.reviewer_id").value("demo-manager"))
                .andExpect(jsonPath("$.result.replacement_order_id").exists());
        mvc.perform(post("/api/actions/" + id + "/approve").header("Authorization", MANAGER))
                .andExpect(status().isConflict());
    }

    @Test
    void concurrentRetriesCreateExactlyOneAction() throws Exception {
        String key = "race-" + UUID.randomUUID();
        var payload = Json.tree(Json.write(Map.of("order_id", "ord_5001", "sku", "BG-AIRPODS-01",
                "reason", "Damaged on arrival", "idempotency_key", key)));
        List<Callable<String>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            calls.add(() -> actions.request(new ToolActionService.ActionRequest("tkt_9001",
                    "create_replacement_order", payload, "demo-agent")).action().getActionId());
        }
        List<String> ids = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (var f : pool.invokeAll(calls)) {
                ids.add(f.get());
            }
        }
        assertThat(ids).containsOnly(ids.getFirst());
        assertThat(actionRepo.findByIdempotencyKey(key)).get().extracting(ToolAction::getStatus)
                .isEqualTo(ToolAction.Status.approval_required);
    }

    @Test
    void catalogRulesAreEnforced() throws Exception {
        // Coupons are not allowed for refund tickets.
        mvc.perform(post("/api/tickets/tkt_9001/actions").header("Authorization", AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tool_name\":\"issue_coupon\",\"payload\":{\"customer_id\":\"cus_1001\",\"amount\":500,"
                                + "\"reason\":\"x\",\"idempotency_key\":\"" + UUID.randomUUID() + "\"}}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.code").value("tool_not_allowed"));
        // Required fields are checked.
        mvc.perform(post("/api/tickets/tkt_9001/actions").header("Authorization", AGENT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tool_name\":\"create_replacement_order\",\"payload\":{\"order_id\":\"ord_5001\","
                                + "\"idempotency_key\":\"" + UUID.randomUUID() + "\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.missing").isArray());
    }

    private static String body(String tool, String key, String reason) {
        return Json.write(Map.of("tool_name", tool, "payload", Map.of("order_id", "ord_5001", "sku", "BG-AIRPODS-01",
                "reason", reason, "idempotency_key", key)));
    }
}
