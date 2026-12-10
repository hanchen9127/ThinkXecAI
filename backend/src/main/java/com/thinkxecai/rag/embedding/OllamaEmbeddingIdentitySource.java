package com.thinkxecai.rag.embedding;

import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Reads the configured model's digest from Ollama's model list ({@code GET /api/tags}) on every call, so a model
 * pulled again while the backend runs is seen at the next embedding (ADR 078); the input is the configured one
 * (ADR 081). The request goes through the
 * {@link OllamaApi} that {@code OllamaConfig} gives its timeouts.
 */
@Component
public class OllamaEmbeddingIdentitySource implements EmbeddingIdentitySource {

    private static final String PROVIDER = "ollama";
    private static final String DEFAULT_TAG = ":latest";

    private final OllamaApi ollamaApi;
    private final String model;
    private final EmbeddingInput input;

    public OllamaEmbeddingIdentitySource(OllamaApi ollamaApi,
                                         @Value("${spring.ai.ollama.embedding.options.model}") String model,
                                         EmbeddingProperties properties) {
        this.ollamaApi = ollamaApi;
        this.model = model;
        this.input = properties.embeddingInput();
    }

    @Override
    public EmbeddingIdentity current() {
        List<OllamaApi.Model> models = ollamaApi.listModels().models();
        OllamaApi.Model listed = models == null ? null : models.stream()
                .filter(m -> isConfiguredModel(m.name()))
                .findFirst()
                .orElse(null);
        if (listed == null || listed.digest() == null || listed.digest().isBlank()) {
            throw new IllegalStateException("Ollama does not list the embedding model " + model + " with a digest");
        }
        return new EmbeddingIdentity(PROVIDER, model, listed.digest(), EmbeddingIdentity.DIMENSIONS,
                input.configName());
    }

    /**
     * Ollama lists a model pulled without a tag as {@code <name>:latest}. A tagged name matches only itself, since
     * Ollama never lists a name with two tags.
     */
    private boolean isConfiguredModel(String name) {
        return model.equals(name) || (model + DEFAULT_TAG).equals(name);
    }

}
