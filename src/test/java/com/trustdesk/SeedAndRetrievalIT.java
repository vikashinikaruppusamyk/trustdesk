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
    void apiRequiresTokenAndManagerRole() throws Exception {
        mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/tickets").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/evals")
                .header("Authorization", AGENT)).andExpect(status().isForbidden());
    }
}
