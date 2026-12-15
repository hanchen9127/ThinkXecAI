package com.thinkxecai.rag.retrieval;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.thinkxecai.rag.retrieval.ReciprocalRankFusionTest.dense;
import static com.thinkxecai.rag.retrieval.ReciprocalRankFusionTest.keyword;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** How the stages are connected (ADR 087), with given lists and a re-ranker that turns its candidates around. */
class HybridRetrievalTest {

    private static final int CANDIDATES = 40;
    private static final int RERANKED = 20;
    private static final String QUERY = "query";
    private static final List<UUID> KBS = List.of(UUID.randomUUID(), UUID.randomUUID());
    private static final MetadataFilter FILTER = new MetadataFilter(null, "2026-01-01", null, null);

    private final DenseRetriever dense = mock(DenseRetriever.class);
    private final KeywordRetriever keyword = mock(KeywordRetriever.class);
    private final List<List<RetrievedChunk>> reranked = new ArrayList<>();
    private Reranker reranker;

    @BeforeEach
    void lastCandidateFirst() {
        reranker = (query, candidates, limit) -> {
            assertThat(query).isEqualTo(QUERY);
            reranked.add(candidates);
            List<RetrievedChunk> turned = new ArrayList<>(candidates);
            Collections.reverse(turned);
            return turned.stream().limit(limit).toList();
        };
    }

    // Scenario: The re-ranker decides the final order
    @Test
    void theRerankerGetsTheFusedListAndItsOrderIsReturned() {
        finds(dense("A", "B"), keyword("B", "C"));

        List<RetrievedChunk> result = retrieve(2);

        assertThat(reranked).singleElement().satisfies(candidates ->
                assertThat(candidates).extracting(RetrievedChunk::title).containsExactly("B", "A", "C"));
        assertThat(result).extracting(RetrievedChunk::title).containsExactly("C", "A");
    }

    // Scenario: Only the best fused sections are re-ranked
    @Test
    void onlyTheBestFusedSectionsAreReranked() {
        String[] titles = IntStream.range(0, CANDIDATES).mapToObj(i -> "S" + i).toArray(String[]::new);
        finds(dense(titles), List.of());

        retrieve(3);

        assertThat(reranked.get(0)).extracting(RetrievedChunk::title)
                .containsExactlyElementsOf(List.of(titles).subList(0, RERANKED));
    }

    // Scenario: A section only keyword search finds
    @Test
    void aSectionOnlyKeywordSearchFindsIsReturnedWithoutADenseRank() {
        finds(dense("A"), keyword("ERR_4012"));

        assertThat(retrieve(1)).singleElement().satisfies(section -> {
            assertThat(section.title()).isEqualTo("ERR_4012");
            assertThat(section.provenance().denseRank()).isNull();
            assertThat(section.provenance().keywordRank()).isEqualTo(1);
        });
    }

    // Scenario: Keyword search finds nothing (and the other way round)
    @Test
    void oneSearchFindingNothingLeavesTheOthersSections() {
        finds(dense("A", "B"), List.of());
        assertThat(retrieve(3)).extracting(RetrievedChunk::title).containsExactly("B", "A");

        finds(List.of(), keyword("C"));
        assertThat(retrieve(3)).extracting(RetrievedChunk::title).containsExactly("C");
    }

    // Scenario: A failing stage
    @Test
    void aFailingDenseSearchFailsTheRetrieval() {
        finds(dense("A"), keyword("A"));
        when(dense.candidates(anyString(), any(), any(), anyInt())).thenThrow(new IllegalStateException("dense down"));

        assertThatThrownBy(() -> retrieve(3)).hasMessage("dense down");
    }

    @Test
    void aFailingKeywordSearchFailsTheRetrieval() {
        finds(dense("A"), keyword("A"));
        when(keyword.candidates(anyString(), any(), any(), anyInt()))
                .thenThrow(new IllegalStateException("keyword down"));

        assertThatThrownBy(() -> retrieve(3)).hasMessage("keyword down");
    }

    @Test
    void aFailingRerankerFailsTheRetrieval() {
        finds(dense("A"), keyword("A"));
        reranker = (query, candidates, limit) -> {
            throw new IllegalStateException("re-ranker down");
        };

        assertThatThrownBy(() -> retrieve(3)).hasMessage("re-ranker down");
    }

    // Scenario: A count out of range
    @ParameterizedTest
    @ValueSource(ints = {19, 101, 0, -1})
    void aCountOutOfRangeStopsStartup(int count) {
        assertThatThrownBy(() -> strategy(count, 30)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.hybrid.candidates must be between 20 and 100, got " + count);
        assertThatThrownBy(() -> strategy(50, count)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.hybrid.rerank-candidates must be between 20 and 100, got " + count);
    }

    @Test
    void theSmallestAndLargestCountsAreAccepted() {
        assertThatCode(() -> {
            strategy(20, 100);
            strategy(100, 20);
        }).doesNotThrowAnyException();
    }

    /** Both searches get the request's query, knowledge bases and filter, and the configured count. */
    private void finds(List<RetrievedChunk> denseSections, List<RetrievedChunk> keywordSections) {
        when(dense.candidates(QUERY, KBS, FILTER, CANDIDATES)).thenReturn(denseSections);
        when(keyword.candidates(QUERY, KBS, FILTER, CANDIDATES)).thenReturn(keywordSections);
    }

    private List<RetrievedChunk> retrieve(int k) {
        return strategy(CANDIDATES, RERANKED).retrieve(new RetrievalRequest(QUERY, KBS, FILTER, k));
    }

    private HybridRetrieval strategy(int candidates, int rerankCandidates) {
        return new HybridRetrieval(dense, keyword, new ReciprocalRankFusion(), reranker, candidates, rerankCandidates);
    }

}
