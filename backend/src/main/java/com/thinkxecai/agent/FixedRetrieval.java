package com.thinkxecai.agent;

import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievedChunk;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The retrieval a run's RAG mode planned before the first Think, bound to the mode, its strategy and k, the
 * agent's knowledge bases, and the filter (ADR 070): the run only supplies the question. It also knows what
 * the retrieval log records of it (ADR 074).
 */
final class FixedRetrieval {

    /** What a retrieval returned, and how long it took. */
    record Result(List<RetrievedChunk> chunks, int durationMs) {
    }

    private final String mode;
    private final RetrievalStrategy strategy;
    private final List<UUID> knowledgeBaseIds;
    private final MetadataFilter filter;
    private final int k;

    FixedRetrieval(String mode, RetrievalStrategy strategy, List<UUID> knowledgeBaseIds, MetadataFilter filter, int k) {
        this.mode = mode;
        this.strategy = strategy;
        this.knowledgeBaseIds = List.copyOf(knowledgeBaseIds);
        this.filter = filter;
        this.k = k;
    }

    /**
     * Ranked sections for {@code query}, timed around the strategy's call; throws when retrieval fails (a
     * strategy that returns no list, or a section without provenance, included), never returns another strategy's
     * results. A section without provenance could be logged but not listed (ADR 074).
     */
    Result retrieve(String query) {
        long start = System.nanoTime();
        List<RetrievedChunk> chunks = Objects.requireNonNull(
                strategy.retrieve(new RetrievalRequest(query, knowledgeBaseIds, filter, k)),
                "The retrieval strategy returned no list");
        if (chunks.stream().anyMatch(chunk -> chunk.provenance() == null)) {
            throw new IllegalStateException("The retrieval strategy returned a section without provenance");
        }
        int durationMs = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - start) / 1_000_000);
        return new Result(chunks, durationMs);
    }

    /** The log row of a retrieval that returned {@code result} for {@code query}, made for {@code triggerMessageId}. */
    RetrievalLogEntry logEntry(UUID sessionId, UUID triggerMessageId, String query, Result result) {
        return RetrievalLogEntry.retrieval(sessionId, triggerMessageId, mode, strategy.name(), query, filter,
                knowledgeBaseIds, result.chunks(), result.durationMs());
    }

}
