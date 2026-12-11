# 2. PostgreSQL full-text search for retrieval

Status: accepted

## Context
Drafts must cite policy documents. The knowledge base is eight Markdown documents with clear section headings. The brief allows keyword search.

## Decision
Documents are split into one chunk per `##` section and stored with a weighted `tsvector` (headings above body). Search uses `ts_rank_cd` with OR-ed query terms and returns the best chunk per document. Retrieval adds the governing policy for the triaged category and the security policy when a guardrail fires. Quarantined documents are never returned.

## Alternatives considered
- Vector database: better recall on paraphrases, but a second datastore, an embedding model and less explainable ranking for eight documents.
- pgvector hybrid search: the likely next step when the corpus grows.

## Consequences
No extra infrastructure, deterministic and explainable ranking, testable in integration tests. Synonyms with no shared words can be missed; category routing covers the current set.
