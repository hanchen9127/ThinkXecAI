package com.thinkxecai.rag.retrieval;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.List;
import java.util.UUID;

/**
 * One retrieved section, with what the model is shown (title, content, the document and knowledge-base
 * names) and what a later trace or evaluation needs (the ids, the final rank, the provenance, and the
 * document's metadata).
 *
 * @param headingPath the titles from the outermost enclosing heading down to the section's own, as stored; empty
 *                    for a section stored without one. The re-ranker reads it; the retrieval log does not keep it
 * @param rank        the final rank in the strategy's result, from 1
 * @param metadata    what the document's front matter says about it; null when it says none of the fields, and in a
 *                    logged section from before they were kept (ADR 091)
 */
public record RetrievedChunk(UUID chunkId, UUID documentId, UUID kbId, String title,
                             @JsonIgnore List<String> headingPath, String content, String documentName, String kbName,
                             int rank, Provenance provenance, DocumentMetadata metadata) {

    public RetrievedChunk {
        headingPath = headingPath == null ? List.of() : List.copyOf(headingPath);
    }

    /** The same section with the rank and provenance a later stage gives it. */
    RetrievedChunk rankedAgain(int newRank, Provenance newProvenance) {
        return new RetrievedChunk(chunkId, documentId, kbId, title, headingPath, content, documentName, kbName,
                newRank, newProvenance, metadata);
    }

}
