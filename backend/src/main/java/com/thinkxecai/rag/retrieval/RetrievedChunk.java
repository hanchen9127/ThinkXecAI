package com.thinkxecai.rag.retrieval;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.List;
import java.util.UUID;

/**
 * One retrieved section, with what the model is shown (title, content, the document and knowledge-base
 * names) and what a later trace or evaluation needs (the ids, the final rank, and the provenance).
 *
 * @param headingPath the titles from the outermost enclosing heading down to the section's own, as stored; the title
 *                    alone for a section stored without one. The re-ranker reads it; the retrieval log does not keep it
 * @param rank        the final rank in the strategy's result, from 1
 */
public record RetrievedChunk(UUID chunkId, UUID documentId, UUID kbId, String title,
                             @JsonIgnore List<String> headingPath, String content, String documentName, String kbName,
                             int rank, Provenance provenance) {

    public RetrievedChunk {
        headingPath = headingPath == null || headingPath.isEmpty() ? List.of(title) : List.copyOf(headingPath);
    }

    /** A section stored without a heading path. */
    public RetrievedChunk(UUID chunkId, UUID documentId, UUID kbId, String title, String content, String documentName,
                          String kbName, int rank, Provenance provenance) {
        this(chunkId, documentId, kbId, title, null, content, documentName, kbName, rank, provenance);
    }

    /** The same section with the rank and provenance a later stage gives it. */
    RetrievedChunk rankedAgain(int newRank, Provenance newProvenance) {
        return new RetrievedChunk(chunkId, documentId, kbId, title, headingPath, content, documentName, kbName,
                newRank, newProvenance);
    }

}
