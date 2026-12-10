package com.thinkxecai.config;

import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingProperties;
import com.thinkxecai.rag.embedding.OllamaEmbeddingIdentitySource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Calls the local Ollama bge-m3 model (needs Ollama running with bge-m3 pulled). Vectors must fit
 * {@code chunk_bge_m3.embedding VECTOR(1024)} and have unit length, so L2 distance ranks like cosine similarity.
 */
@Tag("external")
@SpringBootTest
class OllamaEmbeddingExternalTest {

    @Autowired
    private EmbeddingModel embeddingModel;

    @Autowired
    private OllamaApi ollamaApi;

    @Value("${spring.ai.ollama.embedding.options.model}")
    private String model;

    @Autowired
    private EmbeddingProperties embeddingProperties;

    /** The real source, not the tests' fixed one: Ollama lists the configured model with a digest (ADR 078). */
    @Test
    void ollamaListsTheConfiguredModelWithADigest() {
        EmbeddingIdentity identity = new OllamaEmbeddingIdentitySource(ollamaApi, model, embeddingProperties).current();

        assertThat(identity.provider()).isEqualTo("ollama");
        assertThat(identity.model()).isEqualTo("bge-m3");
        assertThat(identity.digest()).isNotBlank();
        assertThat(identity.dimensions()).isEqualTo(1024);
        assertThat(identity.input()).isEqualTo(embeddingProperties.input());
    }

    @Test
    void bgeM3ReturnsUnitLength1024DimensionVectors() {
        List<float[]> vectors = embeddingModel.embed(List.of("安装", "How to configure the HNSW index"));

        assertThat(vectors).hasSize(2).allSatisfy(vector -> {
            assertThat(vector).hasSize(1024);
            assertThat(length(vector)).isCloseTo(1.0, within(1e-3));
        });
    }

    private static double length(float[] vector) {
        double sum = 0;
        for (float value : vector) {
            sum += value * value;
        }
        return Math.sqrt(sum);
    }

}
