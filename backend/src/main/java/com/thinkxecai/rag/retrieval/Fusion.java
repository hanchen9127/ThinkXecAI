package com.thinkxecai.rag.retrieval;

import java.util.List;

/**
 * A pipeline stage that merges the ranked lists of several {@link Retriever}s into one, each section once and
 * ranked from 1. A merged section keeps the rank every list gave it and gains a fused score.
 */
public interface Fusion {

    /** @param rankedLists each best first; on equal scores the sections of an earlier list come first */
    List<RetrievedChunk> fuse(List<List<RetrievedChunk>> rankedLists);

}
