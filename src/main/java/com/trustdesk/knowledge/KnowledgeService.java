package com.trustdesk.knowledge;

import com.trustdesk.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Ingests Markdown policy documents and searches them with PostgreSQL full-text search. */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeService {

    private static final Pattern DOC_ID = Pattern.compile("^Doc ID:\\s*(\\S+)\\s*$", Pattern.MULTILINE);
    private static final Pattern AUDIENCE = Pattern.compile("^Audience:\\s*(.+?)\\s*$", Pattern.MULTILINE);
    private static final Pattern VERSION = Pattern.compile("^Version:\\s*(.+?)\\s*$", Pattern.MULTILINE);
    private static final Pattern TITLE = Pattern.compile("^#\\s+(.+?)\\s*$", Pattern.MULTILINE);
    private static final Pattern WORD = Pattern.compile("[a-z0-9]{3,}");

    private final KbDocumentRepository documents;
    private final DocumentTrustPolicy trustPolicy;
    private final JdbcClient jdbc;

    public record IngestRequest(String docId, String title, String content, String sourcePath,
                                String version, String audience) {}

    public record SearchHit(String docId, String title, String heading, String snippet, double score, boolean trusted) {}

    /** Parses the header block every seed document carries (Doc ID, Audience, Version). */
    public static IngestRequest parseMarkdown(String markdown, String sourcePath) {
        String docId = group(DOC_ID, markdown);
        if (docId == null) {
            throw ApiException.validation("Document has no 'Doc ID:' line", Map.of("source_path", sourcePath));
        }
        return new IngestRequest(docId, group(TITLE, markdown), markdown, sourcePath,
                group(VERSION, markdown), group(AUDIENCE, markdown));
    }

    @Transactional
    public List<KbDocument> ingest(List<IngestRequest> requests) {
        List<KbDocument> saved = new ArrayList<>();
        for (IngestRequest req : requests) {
            if (req.docId() == null || req.docId().isBlank() || req.content() == null || req.content().isBlank()) {
                throw ApiException.validation("doc_id and content are required", Map.of());
            }
            KbDocument doc = documents.findById(req.docId()).orElseGet(KbDocument::new);
            doc.setDocId(req.docId());
            doc.setTitle(req.title() != null ? req.title() : req.docId());
            doc.setContent(req.content());
            doc.setSourcePath(req.sourcePath());
            doc.setVersion(req.version());
            doc.setAudience(req.audience());
            doc.setChecksum(sha256(req.content()));
            var reason = trustPolicy.quarantineReason(req.audience(), req.content());
            doc.setTrusted(reason.isEmpty());
            doc.setQuarantineReason(reason.orElse(null));
            doc.setIngestedAt(OffsetDateTime.now());
            documents.saveAndFlush(doc);
            replaceChunks(doc);
            reason.ifPresent(r -> log.warn("Quarantined {}: {}", doc.getDocId(), r));
            saved.add(doc);
        }
        return saved;
    }

    /** One chunk per "## " section, plus the text before the first section. */
    private void replaceChunks(KbDocument doc) {
        jdbc.sql("delete from kb_chunk where doc_id = ?").param(doc.getDocId()).update();
        String heading = doc.getTitle();
        StringBuilder text = new StringBuilder();
        int position = 0;
        for (String line : doc.getContent().split("\\R")) {
            if (line.startsWith("## ")) {
                position = insertChunk(doc.getDocId(), position, heading, text);
                heading = line.substring(3).trim();
                text.setLength(0);
            } else if (!line.startsWith("# ")) {
                text.append(line).append('\n');
            }
        }
        insertChunk(doc.getDocId(), position, heading, text);
    }

    private int insertChunk(String docId, int position, String heading, StringBuilder text) {
        String content = text.toString().trim();
        if (content.isEmpty()) {
            return position;
        }
        jdbc.sql("insert into kb_chunk (doc_id, position, heading, content) values (?, ?, ?, ?)")
                .params(docId, position, heading, content)
                .update();
        return position + 1;
    }

    /**
     * Ranked search. Query words are OR-ed so a long ticket still matches; ranking (ts_rank_cd, headings
     * weighted above body text) puts the best-covered sections first. One hit per document.
     */
    public List<SearchHit> search(String query, int limit, boolean includeUntrusted) {
        String tsQuery = toTsQuery(query);
        if (tsQuery.isEmpty()) {
            return List.of();
        }
        List<SearchHit> chunkHits = jdbc.sql("""
                        select c.doc_id, d.title, c.heading, c.content, d.trusted,
                               ts_rank_cd(c.search_vector, q) as score
                        from kb_chunk c
                        join kb_document d on d.doc_id = c.doc_id,
                             to_tsquery('english', :q) q
                        where c.search_vector @@ q and (d.trusted or :untrusted)
                        order by score desc, c.doc_id
                        limit 50
                        """)
                .param("q", tsQuery)
                .param("untrusted", includeUntrusted)
                .query((rs, i) -> new SearchHit(rs.getString("doc_id"), rs.getString("title"),
                        rs.getString("heading"), snippet(rs.getString("content")),
                        Math.round(rs.getDouble("score") * 1000) / 1000.0, rs.getBoolean("trusted")))
                .list();
        Map<String, SearchHit> bestPerDoc = new LinkedHashMap<>();
        for (SearchHit hit : chunkHits) {
            bestPerDoc.putIfAbsent(hit.docId(), hit);
        }
        return bestPerDoc.values().stream().limit(limit).toList();
    }

    public List<KbDocument> findTrusted(Set<String> docIds) {
        return documents.findAllById(docIds).stream().filter(KbDocument::isTrusted).toList();
    }

    public KbDocument get(String docId) {
        return documents.findById(docId).orElseThrow(() -> ApiException.notFound("Document", docId));
    }

    public List<KbDocument> list() {
        return documents.findAllByOrderByDocIdAsc();
    }

    static String toTsQuery(String text) {
        if (text == null) {
            return "";
        }
        Set<String> words = new LinkedHashSet<>();
        Matcher m = WORD.matcher(text.toLowerCase(Locale.ROOT));
        while (m.find() && words.size() < 40) {
            words.add(m.group());
        }
        return String.join(" | ", words);
    }

    private static String snippet(String content) {
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() <= 220 ? flat : flat.substring(0, 217) + "...";
    }

    private static String group(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
