package com.thinkxecai.rag.embedding;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * {@code thinkxecai.embedding.*}: the embedding input (ADR 081). A missing or unknown input stops startup, naming
 * the setting.
 */
@ConfigurationProperties("thinkxecai.embedding")
public record EmbeddingProperties(String input) {

    public EmbeddingProperties {
        try {
            EmbeddingInput.fromConfigName(input);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("thinkxecai.embedding.input: " + e.getMessage(), e);
        }
    }

    public EmbeddingInput embeddingInput() {
        return EmbeddingInput.fromConfigName(input);
    }

    /** Binds the record at startup. */
    @Configuration
    @EnableConfigurationProperties(EmbeddingProperties.class)
    static class Binding {
    }

}
