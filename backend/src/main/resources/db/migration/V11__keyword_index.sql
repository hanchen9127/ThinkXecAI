-- Keyword search over the stored sections for Hybrid retrieval (ADR 084, ADR 085). The ParadeDB image creates
-- pg_search in new databases itself; a volume created by the previous image does not have it, so it is created
-- here if missing. The server must preload pg_search (docker-compose.yml), or this fails with the extension's
-- own error and startup stops.
CREATE EXTENSION IF NOT EXISTS pg_search;

-- One BM25 index over the sections. kb_id and doc_id are indexed so the knowledge-base and metadata filters are
-- part of the index's own query, never a filter after it, and title and text are split by the ICU tokenizer:
-- Chinese into words, codes such as err_4012 kept whole, case ignored (ADR 085). PostgreSQL keeps it up to date
-- on every insert, update and delete.
CREATE INDEX chunk_bge_m3_bm25 ON chunk_bge_m3
    USING bm25 (id, kb_id, doc_id, (title::pdb.icu), (content::pdb.icu));
