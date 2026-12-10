package com.thinkxecai.config;

import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.embedding.EmbeddingInput;
import com.thinkxecai.rag.embedding.EmbeddingIdentitySource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Tests run without Ollama (CI has none), so the current embedding identity is a fixed one, found by component
 * scanning in every test context. A test that changes the identity replaces this bean with a mock.
 */
@Configuration
public class FixedEmbeddingIdentityConfig {

    public static final EmbeddingIdentity TEST_IDENTITY =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:test", EmbeddingIdentity.DIMENSIONS, EmbeddingInput.TITLE.configName());

    @Bean
    @Primary
    public EmbeddingIdentitySource fixedEmbeddingIdentitySource() {
        return () -> TEST_IDENTITY;
    }

}
