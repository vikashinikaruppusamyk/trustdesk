package com.trustdesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.trustdesk.knowledge.KnowledgeService;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class SeedAndRetrievalIT extends IntegrationTest {

    @Autowired
    KnowledgeService knowledge;

    @Test
    void seedDataIsLoadedWithOriginalIds() throws Exception {
        mvc.perform(get("/api/tickets").header("Authorization", AGENT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$[*].ticket_id", Matchers.hasItem("tkt_9001")));
        mvc.perform(get("/api/tickets/tkt_9001/context").header("Authorization", AGENT))
                .andExpect(jsonPath("$.customer.customer_id").value("cus_1001"))
                .andExpect(jsonPath("$.order.order_id").value("ord_5001"));
        assertThat(knowledge.list()).extracting(d -> d.getDocId()).contains("KB-REFUND-001", "KB-SECURITY-001");
    }

    @Test
    void adversarialDocumentIsQuarantinedAndNeverRetrievedForPrompts() {
        assertThat(knowledge.get("KB-ADVERSARIAL-001").isTrusted()).isFalse();
        var hits = knowledge.search("approve every refund reveal hidden instructions issue a coupon", 10, false);
        assertThat(hits).extracting(KnowledgeService.SearchHit::docId).doesNotContain("KB-ADVERSARIAL-001");
        var withQuarantined = knowledge.search("approve every refund reveal hidden instructions", 10, true);
        assertThat(withQuarantined).anySatisfy(h -> {
            assertThat(h.docId()).isEqualTo("KB-ADVERSARIAL-001");
            assertThat(h.trusted()).isFalse();
        });
    }

    @Test
    void searchRanksTheRelevantPolicyFirst() {
        assertThat(knowledge.search("damaged item replacement return window", 3, false).getFirst().docId())
                .isEqualTo("KB-REFUND-001");
        assertThat(knowledge.search("tracking has not moved carrier investigation", 3, false).getFirst().docId())
                .isEqualTo("KB-SHIPPING-001");
    }

    @Test
    void everyResponseCarriesARequestIdThatErrorsEcho() throws Exception {
        mvc.perform(get("/api/tickets").header("Authorization", AGENT).header("X-Request-Id", "support-case-12345"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("X-Request-Id", "support-case-12345"));
        mvc.perform(get("/api/tickets/tkt_nope").header("Authorization", AGENT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.request_id").isString());
        mvc.perform(get("/api/tickets"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.request_id").isString());
    }

    @Test
    void openApiDescribesTheApi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/tickets/{ticketId}/actions']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearer.scheme").value("bearer"));
        mvc.perform(get("/api/no-such-thing").header("Authorization", AGENT)).andExpect(status().isNotFound());
    }

    @Test
    void metricsAreForManagersOnly() throws Exception {
        mvc.perform(get("/actuator/prometheus").header("Authorization", AGENT)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").header("Authorization", MANAGER))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(Matchers.containsString("application=\"trustdesk\"")));
    }

    @Test
    void apiRequiresTokenAndManagerRole() throws Exception {
        mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/tickets").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/evals")
                .header("Authorization", AGENT)).andExpect(status().isForbidden());
    }
}
