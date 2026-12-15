package com.thinkxecai.rag.retrieval;

import java.util.UUID;

/**
 * One retrieved section, with what the model is shown (title, content, the document and knowledge-base
 * names) and what a later trace or evaluation needs (the ids, the final rank, and the provenance).
 *
 * @param rank the final rank in the strategy's result, from 1
 */
public record RetrievedChunk(UUID chunkId, UUID documentId, UUID kbId, String title, String content,
                             String documentName, String kbName, int rank, Provenance provenance) {

    /** The same section with the rank and provenance a later stage gives it. */
    RetrievedChunk rankedAgain(int newRank, Provenance newProvenance) {
        return new RetrievedChunk(chunkId, documentId, kbId, title, content, documentName, kbName, newRank,
                newProvenance);
    }

}
