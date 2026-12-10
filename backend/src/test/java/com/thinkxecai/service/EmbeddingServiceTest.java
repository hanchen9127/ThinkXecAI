package com.thinkxecai.service;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Embedding of sections for uploads and re-embeds; searching is tested in NaiveRetrievalTest. */
class EmbeddingServiceTest extends ServiceTestSupport {

    @Autowired
    private EmbeddingService embeddingService;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @Test
    void embedReturnsTheModelsVectorsFromOneCall() {
        List<float[]> vectors = List.of(new float[1024], new float[1024]);
        when(embeddingModel.embed(List.of("a", "b"))).thenReturn(vectors);

        assertThat(embeddingService.embed(List.of("a", "b"))).isSameAs(vectors);
        verify(embeddingModel).embed(List.of("a", "b"));
    }

    @Test
    void embeddingNoTextsDoesNotCallTheModel() {
        assertThat(embeddingService.embed(List.of())).isEmpty();
        verify(embeddingModel, never()).embed(anyList());
    }

    /** Scenario "Vectors of another size fail the search", for every embedding (ADR 078). */
    @Test
    void aVectorOfAnotherSizeFailsTheEmbedding() {
        when(embeddingModel.embed(List.of("a", "b"))).thenReturn(List.of(new float[1024], new float[768]));

        assertThatThrownBy(() -> embeddingService.embed(List.of("a", "b")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The embedding model returned a vector of 768 numbers; expected 1024");
    }

    @Test
    void anotherNumberOfVectorsThanTextsFailsTheEmbedding() {
        when(embeddingModel.embed(List.of("a", "b"))).thenReturn(List.of(new float[1024]));
        assertThatThrownBy(() -> embeddingService.embed(List.of("a", "b")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The embedding model returned 1 vectors for 2 texts");

        when(embeddingModel.embed(List.of("a"))).thenReturn(List.of(new float[1024], new float[1024]));
        assertThatThrownBy(() -> embeddingService.embed(List.of("a")))
                .hasMessage("The embedding model returned 2 vectors for 1 texts");
    }

}
