package com.thinkxecai.service.impl;

import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.service.EmbeddingService;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class EmbeddingServiceImpl implements EmbeddingService {

    private final EmbeddingModel embeddingModel;

    public EmbeddingServiceImpl(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (texts.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = embeddingModel.embed(texts);
        if (vectors.size() != texts.size()) {
            // Fewer would fail mid-write; more would put vectors on the wrong sections.
            throw new IllegalStateException("The embedding model returned " + vectors.size() + " vectors for "
                    + texts.size() + " texts");
        }
        vectors.forEach(EmbeddingServiceImpl::checkSize);
        return vectors;
    }

    @Override
    public float[] embed(String text) {
        return checkSize(embeddingModel.embed(text));
    }

    /** A vector of another size belongs to another embedding: it fails like a failing service (ADR 078). */
    private static float[] checkSize(float[] vector) {
        if (vector.length != EmbeddingIdentity.DIMENSIONS) {
            throw new IllegalStateException("The embedding model returned a vector of " + vector.length
                    + " numbers; expected " + EmbeddingIdentity.DIMENSIONS);
        }
        return vector;
    }

}
