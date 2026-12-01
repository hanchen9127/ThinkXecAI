package com.thinkxecai.service;

import java.util.List;

/**
 * Embeddings from local Ollama bge-m3 for an upload's section titles. Searching is a retrieval strategy's
 * job ({@code com.thinkxecai.rag.retrieval}), which embeds its query through the same model.
 */
public interface EmbeddingService {

    /** One unit-length 1024-dimension vector per text, in order, from a single embedding request. */
    List<float[]> embed(List<String> texts);

}
