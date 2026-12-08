package com.thinkxecai.service;

import java.util.List;

/**
 * Embeddings from local Ollama bge-m3: an upload's section titles, and a search's query. A vector of another size
 * than the chunk table holds fails the call (ADR 078).
 */
public interface EmbeddingService {

    /** One unit-length 1024-dimension vector per text, in order, from a single embedding request. */
    List<float[]> embed(List<String> texts);

    /** One unit-length 1024-dimension vector for a search's query. */
    float[] embed(String text);

}
