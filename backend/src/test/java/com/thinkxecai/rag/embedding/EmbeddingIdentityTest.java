package com.thinkxecai.rag.embedding;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Scenario "Each part of the identity is compared": every part on its own makes two identities differ. */
class EmbeddingIdentityTest {

    private static final EmbeddingIdentity CURRENT =
            new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 1024, "title");

    @Test
    void anEqualIdentityHasNoDifferences() {
        assertThat(CURRENT.differences(new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 1024, "title")))
                .isEmpty();
    }

    @Test
    void aDifferentProviderDiffers() {
        assertThat(CURRENT.differences(new EmbeddingIdentity("tei", "bge-m3", "sha256:new", 1024, "title")))
                .containsExactly("provider recorded tei, current ollama");
    }

    @Test
    void aDifferentModelDiffers() {
        assertThat(CURRENT.differences(new EmbeddingIdentity("ollama", "nomic", "sha256:new", 1024, "title")))
                .containsExactly("model recorded nomic, current bge-m3");
    }

    @Test
    void aDifferentDigestDiffers() {
        assertThat(CURRENT.differences(new EmbeddingIdentity("ollama", "bge-m3", "sha256:old", 1024, "title")))
                .containsExactly("digest recorded sha256:old, current sha256:new");
    }

    @Test
    void differentDimensionsDiffer() {
        assertThat(CURRENT.differences(new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 768, "title")))
                .containsExactly("dimensions recorded 768, current 1024");
    }

    @Test
    void aDifferentInputDiffers() {
        assertThat(CURRENT.differences(
                new EmbeddingIdentity("ollama", "bge-m3", "sha256:new", 1024, "title_content")))
                .containsExactly("input recorded title_content, current title");
    }

    @Test
    void everyDifferingPartIsListed() {
        assertThat(CURRENT.differences(new EmbeddingIdentity("ollama", "nomic", "sha256:old", 768, "title")))
                .hasSize(3);
    }

    @Test
    void noRecordedIdentityIsOneDifference() {
        assertThat(CURRENT.differences(null)).containsExactly("no embedding identity recorded");
    }

}
