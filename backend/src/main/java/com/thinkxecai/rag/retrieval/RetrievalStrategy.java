package com.thinkxecai.rag.retrieval;

import java.util.List;
import java.util.Map;

/**
 * How to retrieve: turns a query into ranked sections (ADR 070). Each implementation is a Spring bean,
 * found by {@link RetrievalStrategyRegistry} under the name it gives. A failure is thrown, never replaced
 * by another strategy's results.
 */
public interface RetrievalStrategy {

    /** Unique among strategies, for example {@code "naive"}. */
    String name();

    /**
     * The settings its results depend on, by name, as an evaluation run records them (ADR 089): none unless a
     * strategy has some.
     */
    default Map<String, Integer> settings() {
        return Map.of();
    }

    /** At most {@code request.k()} sections, best first, ranked from 1. */
    List<RetrievedChunk> retrieve(RetrievalRequest request);

}
