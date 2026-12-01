package com.thinkxecai.agent;

import com.thinkxecai.rag.retrieval.RetrievedChunk;

import java.util.List;

/**
 * The retrieval a run's RAG mode planned before the first Think, bound to the mode's strategy, k, and the
 * agent's knowledge bases (ADR 070): the run only supplies the question.
 */
@FunctionalInterface
interface FixedRetrieval {

    /** Ranked sections for {@code query}; throws when retrieval fails, never returns another strategy's results. */
    List<RetrievedChunk> retrieve(String query);

}
