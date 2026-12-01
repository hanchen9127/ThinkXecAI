package com.thinkxecai.rag.retrieval;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Naive: dense candidates only, the nearest k across all requested knowledge bases as one list (ADR 070).
 * The baseline every other strategy is compared against.
 */
@Component
public class NaiveRetrieval implements RetrievalStrategy {

    public static final String NAME = "naive";

    private final Retriever dense;

    public NaiveRetrieval(DenseRetriever dense) {
        this.dense = dense;
    }

    @Override
    public String name() {
        return NAME;
    }

    /** The dense ranks are the final ranks: nothing re-orders them. */
    @Override
    public List<RetrievedChunk> retrieve(RetrievalRequest request) {
        return dense.candidates(request.query(), request.kbIds(), request.filter(), request.k());
    }

}
