package com.thinkxecai.service;

import java.util.List;

/**
 * Embeddings from local Ollama bge-m3: the sections of an upload or a re-embed, and a search's query. A vector of
 * another size than the chunk table holds, or another number of vectors than texts, fails the call (ADR 078).
 */
public interface EmbeddingService {

    /** The most texts one request carries: an upload's sections (ADR 036), a re-embed's batch (ADR 081). */
    int MAX_TEXTS = 500;

    /** One unit-length 1024-dimension vector per text, in order, from a single embedding request. */
    List<float[]> embed(List<String> texts);

    /** One unit-length 1024-dimension vector for a search's query. */
    float[] embed(String text);

}
