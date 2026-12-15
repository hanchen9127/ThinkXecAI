-- Vector search compares the question with every section it covers (ADR 088). The HNSW index of V1 is approximate:
-- whenever PostgreSQL chose it, a search could miss sections, even the nearest. The embeddings are unchanged.
DROP INDEX IF EXISTS chunk_bge_m3_embedding_idx;
