package com.thinkxecai.rag.retrieval;

import java.util.List;

/**
 * How to retrieve: turns a query into ranked sections (ADR 070). Each implementation is a Spring bean,
 * found by {@link RetrievalStrategyRegistry} under the name it gives. A failure is thrown, never replaced
 * by another strategy's results.
 */
public interface RetrievalStrategy {

    /** Unique among strategies, for example {@code "naive"}. */
    String name();

    /** At most {@code request.k()} sections, best first, ranked from 1. */
    List<RetrievedChunk> retrieve(RetrievalRequest request);

}
