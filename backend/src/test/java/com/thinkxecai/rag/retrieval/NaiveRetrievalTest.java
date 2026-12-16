package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Naive strategy against the real database (knowledge-retrieval spec). The tests of version 1's search
 * (nearer chunks elsewhere, embedding outside the transaction, top 3) moved here with their assertions.
 */
class NaiveRetrievalTest extends ServiceTestSupport {

    private static final int DIMENSIONS = 1024;
    private static final String QUERY = "query";

    @Autowired
    private NaiveRetrieval naive;

    @Autowired
    private ChunkMapper chunkMapper;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    // Scenario: The three nearest sections come back, nearest first
    @Test
    void searchReturnsTheThreeNearestOfMoreChunks() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        for (int i = 5; i >= 1; i--) {
            insertChunk(kb, doc, "chunk " + i, vector(0, 1f, 3, i / 10f));
        }

        List<RetrievedChunk> results = naive.retrieve(request(List.of(kb), 3));

        assertThat(results).extracting(RetrievedChunk::title).containsExactly("chunk 1", "chunk 2", "chunk 3");
        assertThat(results).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3);
    }

    // Scenario: A small knowledge base returns what it has
    @Test
    void aSmallKnowledgeBaseReturnsWhatItHasAndAnEmptyOneNothing() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID kb = insertKnowledgeBase("small");
        UUID doc = insertDocument(kb, "doc.md");
        insertChunk(kb, doc, "second", vector(0, 0.8f, 1, 0.6f));
        insertChunk(kb, doc, "first", queryVector());

        assertThat(naive.retrieve(request(List.of(kb), 3))).extracting(RetrievedChunk::title)
                .containsExactly("first", "second");
        assertThat(naive.retrieve(request(List.of(insertKnowledgeBase("empty")), 3))).isEmpty();
    }

    // Scenario: Another knowledge base's sections are never returned
    @Test
    void anotherKnowledgeBasesSectionsAreNeverReturned() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID mine = insertKnowledgeBase("mine");
        UUID theirs = insertKnowledgeBase("theirs");
        insertChunk(mine, insertDocument(mine, "mine.md"), "Refunds", vector(0, 0.8f, 1, 0.6f));
        insertChunk(theirs, insertDocument(theirs, "theirs.md"), "Refunds", queryVector());

        assertThat(naive.retrieve(request(List.of(mine), 3))).extracting(RetrievedChunk::kbId).containsExactly(mine);
    }

    // Scenario: Several knowledge bases are ranked as one list
    @Test
    void severalKnowledgeBasesAreRankedAsOneList() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID first = insertKnowledgeBase("First");
        UUID second = insertKnowledgeBase("Second");
        UUID firstDoc = insertDocument(first, "first.md");
        for (int i = 1; i <= 3; i++) {
            insertChunk(first, firstDoc, "first " + i, vector(0, 1f, 1, 0.5f + i / 10f));
        }
        UUID secondDoc = insertDocument(second, "second.md");
        for (int i = 1; i <= 3; i++) {
            insertChunk(second, secondDoc, "second " + i, vector(0, 1f, 1, i / 10f));
        }

        List<RetrievedChunk> results = naive.retrieve(request(List.of(first, second), 3));

        assertThat(results).extracting(RetrievedChunk::title).containsExactly("second 1", "second 2", "second 3");
        assertThat(results).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3);
        assertThat(results).extracting(chunk -> chunk.provenance().denseRank()).containsExactly(1, 2, 3);
    }

    // Scenario: Each result names its source
    @Test
    void eachResultNamesItsSource() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID kb = insertKnowledgeBase("Product docs");
        UUID doc = insertDocument(kb, "install.md");
        ChunkEntity chunk = insertChunk(kb, doc, "Database setup", queryVector());

        RetrievedChunk result = naive.retrieve(request(List.of(kb), 3)).get(0);

        assertThat(result).isEqualTo(new RetrievedChunk(chunk.getId(), doc, kb, "Database setup", List.of(),
                "Database setup content", "install.md", "Product docs", 1, Provenance.dense(1), null));
    }

    /** Uploads always give a title; the column does not require one. */
    @Test
    void aSectionWithoutATitleOrHeadingPathDoesNotFailTheSearch() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID kb = insertKnowledgeBase("Product docs");
        ChunkEntity chunk = insertChunk(kb, insertDocument(kb, "install.md"), "Setup", queryVector());
        jdbcTemplate.update("UPDATE chunk_bge_m3 SET title = NULL WHERE id = ?", chunk.getId());

        assertThat(naive.retrieve(request(List.of(kb), 3))).extracting(RetrievedChunk::chunkId)
                .containsExactly(chunk.getId());
    }

    // Scenario: Nearer chunks elsewhere do not hide a knowledge base's own
    @Test
    void nearerChunksElsewhereDoNotHideASmallKnowledgeBasesOwn() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        insertNearChunks();
        UUID smallKb = insertFarChunks();

        assertThat(naive.retrieve(request(List.of(smallKb), 3))).extracting(RetrievedChunk::title)
                .containsExactly("far 1", "far 2", "far 3");
    }

    // Scenario: Leftover rows do not hide the nearest section (ADR 088)
    @Test
    void deletedSectionsNearTheQueryDoNotHideTheStoredOnes() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        jdbcTemplate.update("DELETE FROM chunk_bge_m3 WHERE kb_id = ?", insertNearChunks());
        UUID smallKb = insertFarChunks();
        // Steers PostgreSQL to a vector index if one exists, where the deleted rows are still found first. Each
        // execution is planned anew, because a plan the connection has cached would ignore the first setting.
        jdbcTemplate.execute("SET LOCAL enable_sort = off");
        jdbcTemplate.execute("SET LOCAL plan_cache_mode = force_custom_plan");

        assertThat(naive.retrieve(request(List.of(smallKb), 3))).extracting(RetrievedChunk::title)
                .containsExactly("far 1", "far 2", "far 3");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void theQueryIsEmbeddedBeforeAnyTransactionStarts() {
        AtomicBoolean transactionDuringEmbedding = new AtomicBoolean(true);
        when(embeddingModel.embed(QUERY)).thenAnswer(invocation -> {
            transactionDuringEmbedding.set(TransactionSynchronizationManager.isActualTransactionActive());
            return queryVector();
        });

        assertThat(naive.retrieve(request(List.of(UUID.randomUUID()), 3))).isEmpty();
        assertThat(transactionDuringEmbedding).isFalse();
    }

    // Scenario: A failing embedding call is not repeated (the Ollama client itself has no retry: EmbeddingModelConfigurationTest)
    @Test
    void aFailingEmbeddingFailsTheRetrievalAfterOneCall() {
        when(embeddingModel.embed(anyString())).thenThrow(new IllegalStateException("Ollama is down"));

        assertThatThrownBy(() -> naive.retrieve(request(List.of(UUID.randomUUID()), 3)))
                .hasMessage("Ollama is down");
        verify(embeddingModel, times(1)).embed(anyString());
    }

    // Scenario: Tied sections keep one order (ADR 079)
    @Test
    void sectionsAtTheSameDistanceAreRankedByTheirIdInEverySearch() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            ids.add(insertChunk(kb, doc, "tied " + i, vector(0, 1f, 1, 0.5f)).getId().toString());
        }
        // PostgreSQL orders uuid by its bytes, unsigned, which is the order of the lower-case hex strings.
        List<String> byId = ids.stream().sorted().toList();

        for (int repetition = 0; repetition < 3; repetition++) {
            List<RetrievedChunk> results = naive.retrieve(request(List.of(kb), 6));

            assertThat(results).extracting(chunk -> chunk.chunkId().toString()).containsExactlyElementsOf(byId);
            assertThat(results).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3, 4, 5, 6);
        }
    }

    // Scenario: Tied sections at the limit (ADR 088)
    @Test
    void tiedSectionsAtTheLimitAreChosenByTheirId() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        recordTestIdentity(kb);
        // Highest id first, so the order the rows are stored in is not the order of their ids.
        for (int i = 5; i >= 1; i--) {
            jdbcTemplate.update("""
                    INSERT INTO chunk_bge_m3 (id, kb_id, doc_id, title, content, embedding)
                    VALUES (?, ?, ?, ?, 'tied', ?::vector)""", new UUID(0, i), kb, doc, "tied " + i,
                    Arrays.toString(vector(0, 1f, 1, 0.5f)));
        }

        assertThat(naive.retrieve(request(List.of(kb), 3))).extracting(RetrievedChunk::title)
                .containsExactly("tied 1", "tied 2", "tied 3");
    }

    @Test
    void itIsRegisteredAsNaive() {
        assertThat(naive.name()).isEqualTo("naive");
    }

    private static RetrievalRequest request(List<UUID> kbIds, int k) {
        return new RetrievalRequest(QUERY, kbIds, MetadataFilter.NONE, k);
    }

    /** A knowledge base of 200 chunks right next to {@link #queryVector()}. */
    private UUID insertNearChunks() {
        UUID kb = insertKnowledgeBase("big");
        UUID doc = insertDocument(kb, "big.md");
        for (int i = 1; i <= 200; i++) {
            insertChunk(kb, doc, "near " + i, vector(0, 1f, 1, i / 1000f));
        }
        return kb;
    }

    /** A knowledge base of 3 chunks farther away: "far 1" < "far 2" < "far 3" by distance to the query. */
    private UUID insertFarChunks() {
        UUID kb = insertKnowledgeBase("small");
        UUID doc = insertDocument(kb, "small.md");
        for (int i = 1; i <= 3; i++) {
            insertChunk(kb, doc, "far " + i, vector(1, 1f, 2, i / 1000f));
        }
        return kb;
    }

    private ChunkEntity insertChunk(UUID kbId, UUID docId, String title, float[] embedding) {
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(title + " content").embedding(embedding).build();
        chunkMapper.insert(chunk);
        recordTestIdentity(kbId);
        return chunk;
    }

    private static float[] queryVector() {
        return vector(0, 1f);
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
