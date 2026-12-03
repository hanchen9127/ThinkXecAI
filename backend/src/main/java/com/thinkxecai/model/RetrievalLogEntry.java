package com.thinkxecai.model;

import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * One retrieval_log row (ADR 074): a retrieval a run made, with every section it returned as the model saw
 * it. {@code toolMessageId}, {@code toolName}, and {@code recordIds} belong to {@link Kind#DATA_TOOL} rows,
 * which nothing writes yet; a {@link Kind#RETRIEVAL} row leaves them null.
 *
 * @param id        null until recorded
 * @param createdAt null until recorded; UTC, as every timestamp (ADR 034)
 */
public record RetrievalLogEntry(UUID id, UUID sessionId, UUID triggerMessageId, UUID toolMessageId, Kind kind,
                                String mode, String strategy, String toolName, String query, MetadataFilter filters,
                                List<UUID> kbIds, List<RetrievedChunk> chunks, List<String> recordIds,
                                int durationMs, LocalDateTime createdAt) {

    public enum Kind { RETRIEVAL, DATA_TOOL }

    public RetrievalLogEntry {
        kbIds = List.copyOf(kbIds);
        chunks = List.copyOf(chunks);
        recordIds = recordIds == null ? null : List.copyOf(recordIds);
    }

    /** A fixed retrieval's row, not yet recorded. */
    public static RetrievalLogEntry retrieval(UUID sessionId, UUID triggerMessageId, String mode, String strategy,
                                              String query, MetadataFilter filters, List<UUID> kbIds,
                                              List<RetrievedChunk> chunks, int durationMs) {
        return new RetrievalLogEntry(null, sessionId, triggerMessageId, null, Kind.RETRIEVAL, mode, strategy, null,
                query, filters, kbIds, chunks, null, durationMs, null);
    }

}
