package com.thinkxecai.service;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Embedding for uploads, and the one-knowledge-base search the knowledge tool still uses. The search itself is tested in NaiveRetrievalTest. */
class RagServiceTest extends ServiceTestSupport {

    private static final int DIMENSIONS = 1024;
    private static final String QUERY = "query";

    @Autowired
    private RagService ragService;

    @Autowired
    private ChunkMapper chunkMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @Test
    void searchReturnsTheContentsOfTheThreeNearestThroughNaive() {
        when(embeddingModel.embed(QUERY)).thenReturn(vector(0, 1f));
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int i = 5; i >= 1; i--) {
            chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title("chunk " + i)
                    .content("content " + i).embedding(vector(0, 1f, 3, i / 10f)).build());
        }

        assertThat(ragService.search(kb, QUERY)).containsExactly("content 1", "content 2", "content 3");
    }

    @Test
    void embedReturnsTheModelsVectorsFromOneCall() {
        List<float[]> vectors = List.of(new float[]{1f}, new float[]{2f});
        when(embeddingModel.embed(List.of("a", "b"))).thenReturn(vectors);

        assertThat(ragService.embed(List.of("a", "b"))).isSameAs(vectors);
        verify(embeddingModel).embed(List.of("a", "b"));
    }

    @Test
    void embeddingNoTextsDoesNotCallTheModel() {
        assertThat(ragService.embed(List.of())).isEmpty();
        verify(embeddingModel, never()).embed(anyList());
    }

    /** A 1024-dimension vector from (dimension, value) pairs; all other entries are 0. */
    private static float[] vector(Object... dimensionValuePairs) {
        float[] v = new float[DIMENSIONS];
        for (int i = 0; i < dimensionValuePairs.length; i += 2) {
            v[(int) dimensionValuePairs[i]] = (float) dimensionValuePairs[i + 1];
        }
        return v;
    }

}
