package com.thinkxecai.rag.embedding;

/** The identity of the embedding about to be made, read again before every embedding call (ADR 078). */
public interface EmbeddingIdentitySource {

    /**
     * The current identity. Fails, like a failing embedding service, when the service does not answer or
     * does not list the configured model.
     */
    EmbeddingIdentity current();

}
