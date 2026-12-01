package com.thinkxecai.rag.retrieval;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One retrieval: the query, the knowledge bases to search (always within the agent's, chosen by the
 * runtime), an optional metadata filter, and how many sections to return.
 *
 * @param kbIds not empty: a caller without knowledge bases does not retrieve
 * @param k     at least 1
 */
public record RetrievalRequest(String query, List<UUID> kbIds, MetadataFilter filter, int k) {

    public RetrievalRequest {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(filter, "filter");
        if (kbIds == null || kbIds.isEmpty()) {
            throw new IllegalArgumentException("A retrieval needs at least one knowledge base");
        }
        if (k < 1) {
            throw new IllegalArgumentException("k must be at least 1, got " + k);
        }
        kbIds = List.copyOf(kbIds);
    }

}
