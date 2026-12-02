package com.thinkxecai.rag.mode;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NaiveRagTest {

    private static final RagContext WITH_KB = new RagContext(List.of(UUID.randomUUID()));
    private static final RagContext WITHOUT_KB = new RagContext(List.of());

    private final NaiveRag naive = new NaiveRag(3);

    @Test
    void itPlansTheNaiveStrategyWithKWhenTheAgentHasKnowledgeBases() {
        assertThat(naive.name()).isEqualTo("NAIVE");
        assertThat(naive.strategies()).containsExactly("naive");
        assertThat(naive.plan(WITH_KB)).contains(new RetrievalPlan("naive", 3));
    }

    /** The texts of the rag-modes spec, as the agent form shows them (ADR 071). */
    @Test
    void itDescribesItselfForTheModeList() {
        assertThat(naive.label()).isEqualTo("Naive");
        assertThat(naive.description()).isEqualTo("Searches your knowledge bases with each question, then answers.");
        assertThat(naive.order()).isEqualTo(10);
    }

    // Scenario: No knowledge bases, no retrieval
    @Test
    void anAgentWithoutKnowledgeBasesGetsNoRetrievalAndNoGuidance() {
        assertThat(naive.plan(WITHOUT_KB)).isEmpty();
        assertThat(naive.guidance(WITHOUT_KB)).isEmpty();
    }

    // Scenario: The model cannot search on its own
    @Test
    void itOffersNoRetrievalTool() {
        assertThat(naive.retrievalTools(WITH_KB)).isEmpty();
    }

    @Test
    void itsGuidanceSaysTheSectionsAreAttachedAndAllowsOtherKnowledge() {
        assertThat(naive.guidance(WITH_KB))
                .isEqualTo("Sections retrieved from these knowledge bases for the current question are attached to it "
                        + "under \"Retrieved context:\". Use them where they apply, and say so when they do not "
                        + "contain the answer.")
                .doesNotContainIgnoringCase("only");
    }

    @Test
    void kBelowOneStopsStartup() {
        assertThatThrownBy(() -> new NaiveRag(0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.naive.k must be between 1 and 20, got 0");
    }

    @Test
    void kAboveTwentyStopsStartup() {
        assertThat(new NaiveRag(20).plan(WITH_KB)).contains(new RetrievalPlan("naive", 20));
        assertThatThrownBy(() -> new NaiveRag(21))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.naive.k must be between 1 and 20, got 21");
    }

}
