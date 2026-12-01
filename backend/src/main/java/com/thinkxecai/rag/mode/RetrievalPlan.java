package com.thinkxecai.rag.mode;

/**
 * A fixed retrieval a mode wants before the first Think: which registered strategy, and how many sections.
 * The runtime supplies the query (the question the run answers) and the knowledge bases.
 */
public record RetrievalPlan(String strategy, int k) {

    public RetrievalPlan {
        if (strategy == null || strategy.isBlank()) {
            throw new IllegalArgumentException("A retrieval plan needs a strategy");
        }
        if (k < 1) {
            throw new IllegalArgumentException("k must be at least 1, got " + k);
        }
    }

}
