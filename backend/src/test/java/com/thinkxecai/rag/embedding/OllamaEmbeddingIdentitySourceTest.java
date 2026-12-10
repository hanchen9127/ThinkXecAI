package com.thinkxecai.rag.embedding;

import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.api.OllamaApi;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The current identity from Ollama's model list, read on every call (ADR 078), with the configured input (ADR 081). */
class OllamaEmbeddingIdentitySourceTest {

    private final OllamaApi ollamaApi = mock(OllamaApi.class);

    @Test
    void anUntaggedModelMatchesItsLatestTag() {
        listed(model("llama3:latest", "sha256:llama"), model("bge-m3:latest", "sha256:one"));

        assertThat(source("bge-m3").current())
                .isEqualTo(new EmbeddingIdentity("ollama", "bge-m3", "sha256:one", 1024, "title"));
    }

    // Scenario: The input comes from the configuration
    @Test
    void theIdentityNamesTheConfiguredInput() {
        listed(model("bge-m3:latest", "sha256:one"));

        assertThat(source("bge-m3", "path-content").current().input()).isEqualTo("path-content");
        assertThat(source("bge-m3", "title-content").current().input()).isEqualTo("title-content");
    }

    @Test
    void aModelListedWithoutATagMatches() {
        listed(model("bge-m3", "sha256:one"));

        assertThat(source("bge-m3").current().digest()).isEqualTo("sha256:one");
    }

    @Test
    void aTaggedModelMatchesOnlyItsOwnTag() {
        listed(model("bge-m3:latest", "sha256:latest"), model("bge-m3:567m", "sha256:small"));

        assertThat(source("bge-m3:567m").current().digest()).isEqualTo("sha256:small");
    }

    @Test
    void aTaggedModelDoesNotMatchAnotherTag() {
        listed(model("bge-m3:latest", "sha256:latest"));

        assertThatThrownBy(() -> source("bge-m3:567m").current())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ollama does not list the embedding model bge-m3:567m with a digest");
    }

    /** Scenario "A model pulled again while the backend runs is seen at once". */
    @Test
    void eachCallReadsTheListAgain() {
        EmbeddingIdentitySource source = source("bge-m3");
        listed(model("bge-m3:latest", "sha256:one"));
        assertThat(source.current().digest()).isEqualTo("sha256:one");

        listed(model("bge-m3:latest", "sha256:two"));
        assertThat(source.current().digest()).isEqualTo("sha256:two");
    }

    /** Scenario "A model the service does not list fails the search". */
    @Test
    void aModelThatIsNotListedFails() {
        listed(model("llama3:latest", "sha256:llama"));

        assertThatThrownBy(() -> source("bge-m3").current())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Ollama does not list the embedding model bge-m3 with a digest");
    }

    @Test
    void aModelListedWithoutADigestFails() {
        listed(model("bge-m3:latest", null));

        assertThatThrownBy(() -> source("bge-m3").current()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anEmptyListFails() {
        when(ollamaApi.listModels()).thenReturn(new OllamaApi.ListModelResponse(null));

        assertThatThrownBy(() -> source("bge-m3").current()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aFailingListRequestFails() {
        when(ollamaApi.listModels()).thenThrow(new IllegalStateException("connection refused"));

        assertThatThrownBy(() -> source("bge-m3").current()).hasMessage("connection refused");
    }

    private OllamaEmbeddingIdentitySource source(String model) {
        return source(model, "title");
    }

    private OllamaEmbeddingIdentitySource source(String model, String input) {
        return new OllamaEmbeddingIdentitySource(ollamaApi, model, new EmbeddingProperties(input));
    }

    private void listed(OllamaApi.Model... models) {
        when(ollamaApi.listModels()).thenReturn(new OllamaApi.ListModelResponse(Arrays.asList(models)));
    }

    private static OllamaApi.Model model(String name, String digest) {
        return new OllamaApi.Model(name, name, null, 0L, digest, null);
    }

}
