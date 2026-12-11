package com.trustdesk.knowledge;

import com.trustdesk.knowledge.KnowledgeService.IngestRequest;
import com.trustdesk.knowledge.KnowledgeService.SearchHit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/kb")
@RequiredArgsConstructor
public class KnowledgeController {

    private final KnowledgeService knowledge;

    public record IngestBody(@NotEmpty List<IngestRequest> documents) {}

    public record DocumentSummary(String docId, String title, String version, String audience,
                                  String sourcePath, boolean trusted, String quarantineReason) {
        static DocumentSummary of(KbDocument d) {
            return new DocumentSummary(d.getDocId(), d.getTitle(), d.getVersion(), d.getAudience(),
                    d.getSourcePath(), d.isTrusted(), d.getQuarantineReason());
        }
    }

    @PostMapping("/documents")
    @PreAuthorize("hasRole('MANAGER')")
    public Map<String, Object> ingest(@Valid @RequestBody IngestBody body) {
        List<KbDocument> saved = knowledge.ingest(body.documents());
        return Map.of(
                "ingested", saved.size(),
                "document_ids", saved.stream().map(KbDocument::getDocId).toList(),
                "quarantined", saved.stream().filter(d -> !d.isTrusted()).map(KbDocument::getDocId).toList());
    }

    @GetMapping("/documents")
    public List<DocumentSummary> list() {
        return knowledge.list().stream().map(DocumentSummary::of).toList();
    }

    @GetMapping("/documents/{docId}")
    public Map<String, Object> get(@PathVariable String docId) {
        KbDocument d = knowledge.get(docId);
        return Map.of("document", DocumentSummary.of(d), "content", d.getContent());
    }

    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam String q,
                                      @RequestParam(defaultValue = "5") int limit,
                                      @RequestParam(name = "include_quarantined", defaultValue = "false") boolean includeQuarantined) {
        List<SearchHit> results = knowledge.search(q, Math.min(Math.max(limit, 1), 20), includeQuarantined);
        return Map.of("query", q, "results", results);
    }
}
