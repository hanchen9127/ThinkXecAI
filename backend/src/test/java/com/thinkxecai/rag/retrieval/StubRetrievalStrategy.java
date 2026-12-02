package com.thinkxecai.rag.retrieval;

import java.util.List;

/** A {@link RetrievalStrategy} for tests that only need one registered under a name; it finds nothing. */
public record StubRetrievalStrategy(String name) implements RetrievalStrategy {

    /** A strategy registry holding a stub for each name. */
    public static RetrievalStrategyRegistry registryOf(String... names) {
        return new RetrievalStrategyRegistry(List.of(names).stream()
                .<RetrievalStrategy>map(StubRetrievalStrategy::new)
                .toList());
    }

    @Override
    public List<RetrievedChunk> retrieve(RetrievalRequest request) {
        return List.of();
    }

}
