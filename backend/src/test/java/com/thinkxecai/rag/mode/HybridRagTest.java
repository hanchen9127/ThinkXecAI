package com.thinkxecai.rag.mode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HybridRagTest {

    private static final RagContext WITH_KB = new RagContext(List.of(UUID.randomUUID()));
    private static final RagContext WITHOUT_KB = new RagContext(List.of());

    private final HybridRag hybrid = new HybridRag(3);

    @Test
    void itPlansTheHybridStrategyWithKWhenTheAgentHasKnowledgeBases() {
        assertThat(hybrid.name()).isEqualTo("HYBRID");
        assertThat(hybrid.strategies()).containsExactly("hybrid");
        assertThat(hybrid.plan(WITH_KB)).contains(new RetrievalPlan("hybrid", 3));
    }

    @Test
    void itHasNaivesGuidanceAndNoRetrievalTool() {
        assertThat(hybrid.guidance(WITH_KB)).isNotBlank().isEqualTo(new NaiveRag(3).guidance(WITH_KB));
        assertThat(hybrid.retrievalTools(WITH_KB)).isEmpty();
    }

    // Scenario: A Hybrid agent without knowledge bases
    @Test
    void anAgentWithoutKnowledgeBasesGetsNoRetrievalAndNoGuidance() {
        assertThat(hybrid.plan(WITHOUT_KB)).isEmpty();
        assertThat(hybrid.guidance(WITHOUT_KB)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 21})
    void kOutOfRangeStopsStartupNamingHybridsSetting(int k) {
        assertThatThrownBy(() -> new HybridRag(k))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.hybrid.k must be between 1 and 20, got " + k);
    }

    @Test
    void theSmallestAndLargestKAreAccepted() {
        assertThat(new HybridRag(1).plan(WITH_KB)).contains(new RetrievalPlan("hybrid", 1));
        assertThat(new HybridRag(20).plan(WITH_KB)).contains(new RetrievalPlan("hybrid", 20));
    }

}
