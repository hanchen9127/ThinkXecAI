package com.thinkxecai.rag.retrieval;

import java.util.List;

/**
 * A pipeline stage that orders candidate sections again by how well each one answers the query, and keeps the
 * best {@code limit}, ranked from 1. Every returned section keeps its earlier {@link Provenance} and gains a
 * re-rank score. A failure is thrown: the candidates are never returned in their earlier order instead.
 */
public interface Reranker {

    List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int limit);

}
