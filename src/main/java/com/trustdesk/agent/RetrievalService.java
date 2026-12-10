package com.trustdesk.agent;

import com.trustdesk.knowledge.KbDocument;
import com.trustdesk.knowledge.KnowledgeService;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Picks the policy documents a draft may use: full-text hits for the ticket text, plus the governing policy
 * for the triaged category and for any guardrail that fired. Quarantined documents never come back.
 */
@Service
@RequiredArgsConstructor
public class RetrievalService {

    static final int SEARCH_HITS = 3;
    static final int MAX_DOCS = 4;

    /** The policy that governs each category; a routing rule, not an answer key. */
    private static final Map<String, String> CATEGORY_POLICY = Map.of(
            "refund", "KB-REFUND-001",
            "warranty", "KB-WARRANTY-001",
            "shipping", "KB-SHIPPING-001",
            "billing", "KB-BILLING-001",
            "account_security", "KB-ACCOUNT-001");

    private final KnowledgeService knowledge;

    /** @param reasons why each document was selected, for the trace */
    public record Retrieved(List<KbDocument> documents, Map<String, String> reasons) {
        public List<String> docIds() {
            return documents.stream().map(KbDocument::getDocId).toList();
        }

        public Set<String> docIdSet() {
            return new LinkedHashSet<>(docIds());
        }
    }

    public Retrieved forTicket(String ticketText, String category, PolicyFacts facts) {
        Map<String, String> reasons = new LinkedHashMap<>();
        if (facts.hasGuardFlags()) {
            reasons.put("KB-SECURITY-001", "guardrail flags: " + facts.guardFlags());
        }
        if (facts.safetyIssue()) {
            reasons.putIfAbsent("KB-WARRANTY-001", "safety issue reported");
        }
        String governing = CATEGORY_POLICY.get(category);
        if (governing != null) {
            reasons.putIfAbsent(governing, "governing policy for category " + category);
        }
        for (var hit : knowledge.search(ticketText, SEARCH_HITS, false)) {
            reasons.putIfAbsent(hit.docId(), "full-text match (score " + hit.score() + ")");
        }
        Set<String> wanted = new LinkedHashSet<>(reasons.keySet());
        Map<String, KbDocument> trusted = new LinkedHashMap<>();
        knowledge.findTrusted(wanted).forEach(d -> trusted.put(d.getDocId(), d));
        List<KbDocument> ordered = wanted.stream().filter(trusted::containsKey).map(trusted::get).limit(MAX_DOCS).toList();
        Map<String, String> keptReasons = new LinkedHashMap<>();
        ordered.forEach(d -> keptReasons.put(d.getDocId(), reasons.get(d.getDocId())));
        return new Retrieved(ordered, keptReasons);
    }
}
