package com.thinkxecai.rag.retrieval;

import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The Naive strategy against the real database (knowledge-retrieval spec). The tests of version 1's search
 * (strict-order filtered scan, embedding outside the transaction, top 3) moved here with their assertions.
 */
class NaiveRetrievalTest extends ServiceTestSupport {

    private static final int DIMENSIONS = 1024;
    private static final String QUERY = "query";

    @Autowired
    private NaiveRetrieval naive;

    @MockitoSpyBean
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
        when(embeddingModel.embed(QUERY)).thenReturn(elsewhere());
        UUID kb = insertKnowledgeBase("small");
        UUID doc = insertDocument(kb, "doc.md");
        insertChunk(kb, doc, "second", vector(5, 0.8f, 6, 0.6f));
        insertChunk(kb, doc, "first", vector(5, 1f));

        assertThat(naive.retrieve(request(List.of(kb), 3))).extracting(RetrievedChunk::title)
                .containsExactly("first", "second");
        assertThat(naive.retrieve(request(List.of(insertKnowledgeBase("empty")), 3))).isEmpty();
    }

    // Scenario: Another knowledge base's sections are never returned
    @Test
    void anotherKnowledgeBasesSectionsAreNeverReturned() {
        when(embeddingModel.embed(QUERY)).thenReturn(elsewhere());
        UUID mine = insertKnowledgeBase("mine");
        UUID theirs = insertKnowledgeBase("theirs");
        insertChunk(mine, insertDocument(mine, "mine.md"), "Refunds", vector(5, 0.8f, 6, 0.6f));
        insertChunk(theirs, insertDocument(theirs, "theirs.md"), "Refunds", elsewhere());

        assertThat(naive.retrieve(request(List.of(mine), 3))).extracting(RetrievedChunk::kbId).containsExactly(mine);
    }

    // Scenario: Several knowledge bases are ranked as one list
    @Test
    void severalKnowledgeBasesAreRankedAsOneList() {
        when(embeddingModel.embed(QUERY)).thenReturn(elsewhere());
        UUID first = insertKnowledgeBase("First");
        UUID second = insertKnowledgeBase("Second");
        UUID firstDoc = insertDocument(first, "first.md");
        for (int i = 1; i <= 3; i++) {
            insertChunk(first, firstDoc, "first " + i, vector(5, 1f, 6, 0.5f + i / 10f));
        }
        UUID secondDoc = insertDocument(second, "second.md");
        for (int i = 1; i <= 3; i++) {
            insertChunk(second, secondDoc, "second " + i, vector(5, 1f, 6, i / 10f));
        }

        List<RetrievedChunk> results = naive.retrieve(request(List.of(first, second), 3));

        assertThat(results).extracting(RetrievedChunk::title).containsExactly("second 1", "second 2", "second 3");
        assertThat(results).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3);
        assertThat(results).extracting(chunk -> chunk.provenance().denseRank()).containsExactly(1, 2, 3);
    }

    // Scenario: Each result names its source
    @Test
    void eachResultNamesItsSource() {
        when(embeddingModel.embed(QUERY)).thenReturn(elsewhere());
        UUID kb = insertKnowledgeBase("Product docs");
        UUID doc = insertDocument(kb, "install.md");
        ChunkEntity chunk = insertChunk(kb, doc, "Database setup", elsewhere());

        RetrievedChunk result = naive.retrieve(request(List.of(kb), 3)).get(0);

        assertThat(result).isEqualTo(new RetrievedChunk(chunk.getId(), doc, kb, "Database setup",
                "Database setup content", "install.md", "Product docs", 1, Provenance.dense(1)));
    }

    // Scenario: Nearer chunks elsewhere do not hide a knowledge base's own
    @Test
    void aSmallKnowledgeBaseGetsAllItsNearestChunksThroughTheFilteredIndexScan() {
        UUID smallKb = insertCrowdedNeighbourhood();
        forceTheHnswIndexScan();

        assertThat(naive.retrieve(request(List.of(smallKb), 3))).extracting(RetrievedChunk::title)
                .containsExactly("far 1", "far 2", "far 3");
    }

    /** Proves the setup above: the same index scan without strict ordering finds none of the 3 chunks. */
    @Test
    void withoutStrictOrderTheSameIndexScanReturnsNothingForTheSmallKnowledgeBase() {
        UUID smallKb = insertCrowdedNeighbourhood();
        forceTheHnswIndexScan();

        assertThat(chunkMapper.searchSimilar(new UUID[]{smallKb}, queryVector(), 3)).isEmpty();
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

    /**
     * Without the test's own transaction: the search must open a read-only one, or its SET LOCAL is
     * lost (outside a transaction PostgreSQL only warns) and the strict-order scan silently does not apply.
     */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void theSearchRunsInItsOwnReadOnlyTransactionWithStrictOrdering() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        List<String> duringSearch = new ArrayList<>();
        doAnswer(invocation -> {
            duringSearch.add("read-only " + TransactionSynchronizationManager.isCurrentTransactionReadOnly());
            duringSearch.add(jdbcTemplate.queryForObject("SELECT current_setting('hnsw.iterative_scan', true)", String.class));
            return List.of();
        }).when(chunkMapper).searchSimilar(any(), any(), anyInt());

        naive.retrieve(request(List.of(UUID.randomUUID()), 3));

        assertThat(duringSearch).containsExactly("read-only true", "strict_order");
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
        when(embeddingModel.embed(QUERY)).thenReturn(vector(7, 1f));
        UUID kb = insertKnowledgeBase("kb");
        UUID doc = insertDocument(kb, "doc.md");
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            ids.add(insertChunk(kb, doc, "tied " + i, vector(7, 1f, 8, 0.5f)).getId().toString());
        }
        // PostgreSQL orders uuid by its bytes, unsigned, which is the order of the lower-case hex strings.
        List<String> byId = ids.stream().sorted().toList();

        for (int repetition = 0; repetition < 3; repetition++) {
            List<RetrievedChunk> results = naive.retrieve(request(List.of(kb), 6));

            assertThat(results).extracting(chunk -> chunk.chunkId().toString()).containsExactlyElementsOf(byId);
            assertThat(results).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3, 4, 5, 6);
        }
    }

    @Test
    void itIsRegisteredAsNaive() {
        assertThat(naive.name()).isEqualTo("naive");
    }

    private static RetrievalRequest request(List<UUID> kbIds, int k) {
        return new RetrievalRequest(QUERY, kbIds, MetadataFilter.NONE, k);
    }

    /**
     * 200 chunks right next to the query in one knowledge base, and 3 farther away in another (the
     * Phase 6 measurement). Returns the small knowledge base; its chunks are "far 1" < "far 2" < "far 3"
     * by distance to the query.
     */
    private UUID insertCrowdedNeighbourhood() {
        when(embeddingModel.embed(QUERY)).thenReturn(queryVector());
        UUID bigKb = insertKnowledgeBase("big");
        UUID bigDoc = insertDocument(bigKb, "big.md");
        for (int i = 1; i <= 200; i++) {
            insertChunk(bigKb, bigDoc, "near " + i, vector(0, 1f, 1, i / 1000f));
        }
        UUID smallKb = insertKnowledgeBase("small");
        UUID smallDoc = insertDocument(smallKb, "small.md");
        for (int i = 1; i <= 3; i++) {
            insertChunk(smallKb, smallDoc, "far " + i, vector(1, 1f, 2, i / 1000f));
        }
        return smallKb;
    }

    /**
     * With sorting disabled the only way to return rows by distance is the HNSW index. Disabling only
     * sequential scans is not enough: the planner then uses the kb_id index plus an exact sort. The search is a
     * prepared statement the connection may have run before, and a cached generic plan (an exact scan and sort) is
     * not planned again when enable_sort changes, so each execution is planned on its own.
     */
    private void forceTheHnswIndexScan() {
        jdbcTemplate.execute("SET LOCAL enable_sort = off");
        jdbcTemplate.execute("SET LOCAL plan_cache_mode = force_custom_plan");
    }

    private ChunkEntity insertChunk(UUID kbId, UUID docId, String title, float[] embedding) {
        ChunkEntity chunk = ChunkEntity.builder()
                .kbId(kbId).docId(docId).title(title).content(title + " content").embedding(embedding).build();
        chunkMapper.insert(chunk);
        recordTestIdentity(kbId);
        return chunk;
    }

    /**
     * The query point of the tests that check ranking only, away from {@link #queryVector()}: rows a test
     * inserts are rolled back but stay in the HNSW index until VACUUM, and dead rows at the crowded test's
     * query point make its forced index scan miss the small knowledge base.
     */
    private static float[] elsewhere() {
        return vector(5, 1f);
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
