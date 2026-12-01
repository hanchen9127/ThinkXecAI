package com.thinkxecai.rag.retrieval;

import java.util.List;
import java.util.UUID;

/**
 * A pipeline stage that finds candidates from one source (dense vectors now; keywords in Phase 17), ranked
 * best first, with its own rank set in each section's {@link Provenance}. Strategies are built from stages,
 * so one stage can be swapped without touching the others.
 */
public interface Retriever {

    List<RetrievedChunk> candidates(String query, List<UUID> kbIds, MetadataFilter filter, int limit);

}
