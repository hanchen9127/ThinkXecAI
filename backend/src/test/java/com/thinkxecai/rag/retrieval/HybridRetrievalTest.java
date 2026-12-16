package com.thinkxecai.rag.retrieval;

import com.thinkxecai.model.request.StartEvalRunRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
import static org.mockito.Mockito.verify;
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
            return rankedFrom1(turned).stream().limit(limit).toList();
        };
    }

    // Scenario: The fused and the re-ranked order are combined (fused B, A, C; re-ranked C, A, B: B and C tie)
    @Test
    void theRerankerGetsTheFusedListAndBothOrdersDecide() {
        finds(dense("A", "B"), keyword("B", "C"));

        List<RetrievedChunk> result = retrieve(3);

        assertThat(reranked).singleElement().satisfies(candidates ->
                assertThat(candidates).extracting(RetrievedChunk::title).containsExactly("B", "A", "C"));
        assertThat(result).extracting(RetrievedChunk::title).containsExactly("B", "C", "A");
        assertThat(result).extracting(RetrievedChunk::rank).containsExactly(1, 2, 3);
        assertThat(retrieve(2)).extracting(RetrievedChunk::title).containsExactly("B", "C");
    }

    // Scenario: The re-ranker moves a section up (fused A, B, C, D; re-ranked C, A, B, D)
    @Test
    void aSectionTheRerankerPutsFirstMovesUpPastOnesItPutsLower() {
        finds(dense("A", "B", "C", "D"), List.of());
        reranker = (query, candidates, limit) -> rankedFrom1(List.of(candidates.get(2), candidates.get(0),
                candidates.get(1), candidates.get(3)));

        assertThat(retrieve(4)).extracting(RetrievedChunk::title).containsExactly("A", "C", "B", "D");
    }

    // Scenario: The fused and the re-ranked order are combined (each section keeps what both stages gave it)
    @Test
    void aSectionKeepsItsFirstFusedScoreAndItsRerankScore() {
        finds(dense("A"), List.of());
        reranker = (query, candidates, limit) -> candidates.stream()
                .map(section -> section.rankedAgain(1, section.provenance().reranked(0.4))).toList();

        assertThat(retrieve(1)).extracting(RetrievedChunk::provenance)
                .containsExactly(new Provenance(1, null, 1.0 / 61, 0.4));
    }

    // Scenario: Re-ranking is turned off
    @Test
    void withoutRerankingTheFusedOrderIsReturnedAndTheRerankerIsNotCalled() {
        finds(dense("A", "B"), keyword("B", "C"));

        List<RetrievedChunk> result = strategy(CANDIDATES, 0).retrieve(new RetrievalRequest(QUERY, KBS, FILTER, 2));

        assertThat(result).extracting(RetrievedChunk::title).containsExactly("B", "A");
        assertThat(reranked).isEmpty();
    }

    // Scenario: Only the best fused sections are re-ranked
    @Test
    void onlyTheBestFusedSectionsAreReranked() {
        String[] titles = titles("S", CANDIDATES);
        finds(dense(titles), List.of());

        retrieve(3);

        assertThat(reranked.get(0)).extracting(RetrievedChunk::title)
                .containsExactlyElementsOf(List.of(titles).subList(0, RERANKED));
    }

    // Scenario: A section only keyword search finds
    @Test
    void aSectionOnlyKeywordSearchFindsIsReturnedWithoutADenseRank() {
        finds(dense("A"), keyword("ERR_4012"));

        assertThat(retrieve(2)).last().satisfies(section -> {
            assertThat(section.title()).isEqualTo("ERR_4012");
            assertThat(section.provenance().denseRank()).isNull();
            assertThat(section.provenance().keywordRank()).isEqualTo(1);
        });
    }

    // Scenario: Keyword search finds nothing (and the other way round)
    @Test
    void oneSearchFindingNothingLeavesTheOthersSections() {
        finds(dense("A", "B"), List.of());
        assertThat(retrieve(3)).extracting(RetrievedChunk::title).containsExactly("A", "B");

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
    @ValueSource(ints = {19, 101, 1, -1})
    void aCountOutOfRangeStopsStartup(int count) {
        assertThatThrownBy(() -> strategy(count, 30)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.hybrid.candidates must be between 20 and 100, got " + count);
        assertThatThrownBy(() -> strategy(50, count)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.hybrid.rerank-candidates must be 0 (no re-ranking) or between 20 and 100, got "
                        + count);
    }

    /** Only re-ranking can be turned off; without candidates there would be nothing to fuse. */
    @Test
    void noCandidatesStopsStartup() {
        assertThatThrownBy(() -> strategy(0, 30)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.hybrid.candidates must be between 20 and 100, got 0");
    }

    @Test
    void theSmallestAndLargestCountsAreAccepted() {
        assertThatCode(() -> {
            strategy(20, 100);
            strategy(100, 20);
            strategy(20, 0);
        }).doesNotThrowAnyException();
    }

    /** Two lists that share nothing, so the number re-ranked cannot come from the number found. */
    @Test
    void eachCountIsReadFromItsOwnSetting() {
        when(dense.candidates(QUERY, KBS, FILTER, 41)).thenReturn(dense(titles("dense", 41)));
        when(keyword.candidates(QUERY, KBS, FILTER, 41)).thenReturn(keyword(titles("keyword", 41)));

        new ApplicationContextRunner()
                .withPropertyValues("thinkxecai.rag.hybrid.candidates=41", "thinkxecai.rag.hybrid.rerank-candidates=22")
                .withBean(DenseRetriever.class, () -> dense)
                .withBean(KeywordRetriever.class, () -> keyword)
                .withBean(Reranker.class, () -> reranker)
                .withUserConfiguration(ReciprocalRankFusion.class, HybridRetrieval.class)
                .run(context -> context.getBean(HybridRetrieval.class)
                        .retrieve(new RetrievalRequest(QUERY, KBS, FILTER, 3)));

        verify(dense).candidates(QUERY, KBS, FILTER, 41);
        verify(keyword).candidates(QUERY, KBS, FILTER, 41);
        assertThat(reranked).singleElement().satisfies(candidates -> assertThat(candidates).hasSize(22));
    }

    // Scenario: A Hybrid run names its counts (what the strategy reports)
    @Test
    void theCountsAreReportedAsSettings() {
        assertThat(strategy(41, 22).settings()).isEqualTo(Map.of("candidates", 41, "rerankCandidates", 22));
    }

    /** Fewer re-ranked sections than an evaluation run's largest k would lower its recall unseen. */
    @Test
    void theRerankedSectionsCanFillTheLargestEvaluationK() {
        assertThatThrownBy(() -> strategy(50, StartEvalRunRequest.MAX_K - 1))
                .isInstanceOf(IllegalStateException.class);
    }

    /** As a re-ranker gives its sections. */
    private static List<RetrievedChunk> rankedFrom1(List<RetrievedChunk> sections) {
        List<RetrievedChunk> ranked = new ArrayList<>();
        sections.forEach(section -> ranked.add(section.rankedAgain(ranked.size() + 1, section.provenance())));
        return ranked;
    }

    private static String[] titles(String list, int count) {
        return IntStream.range(0, count).mapToObj(i -> list + " " + i).toArray(String[]::new);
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
