package com.thinkxecai.rag.mode;

import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.rag.retrieval.StubRetrievalStrategy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagModeRegistryTest {

    private static final RetrievalStrategyRegistry STRATEGIES = StubRetrievalStrategy.registryOf("naive", "dense");

    @Test
    void modesAreFoundByTheNameTheyGiveAndTheirNamesAreTheValidModes() {
        RagMode naive = mode("NAIVE", "naive");
        RagModeRegistry registry = new RagModeRegistry(List.of(mode("OTHER", "dense"), naive), STRATEGIES);

        assertThat(registry.get("NAIVE")).isSameAs(naive);
        assertThat(registry.names()).containsExactly("NAIVE", "OTHER");
    }

    // Scenario: A mode needing a missing strategy stops startup
    @Test
    void aModeUsingAnUnregisteredStrategyStopsStartupNamingIt() {
        List<RagMode> modes = List.of(mode("NAIVE", "naive"), mode("HYBRID", "hybrid"));

        assertThatThrownBy(() -> new RagModeRegistry(modes, STRATEGIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("RAG modes use unregistered retrieval strategies: HYBRID uses hybrid");
    }

    @Test
    void aDuplicateModeNameStopsStartupNamingIt() {
        List<RagMode> modes = List.of(mode("NAIVE", "naive"), mode("NAIVE", "dense"));

        assertThatThrownBy(() -> new RagModeRegistry(modes, STRATEGIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Duplicate RAG mode names: NAIVE");
    }

    @Test
    void aBlankModeNameStopsStartup() {
        assertThatThrownBy(() -> new RagModeRegistry(List.of(mode("", "naive")), STRATEGIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("RAG modes without a name: ");
    }

    @Test
    void anUnknownModeIsRefusedNamingTheRegisteredOnes() {
        RagModeRegistry registry = new RagModeRegistry(List.of(mode("NAIVE", "naive")), STRATEGIES);

        assertThatThrownBy(() -> registry.get("AGENTIC"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown RAG mode: AGENTIC (registered: NAIVE)");
    }

    // Scenario: A mode without a description stops startup
    @Test
    void aModeWithoutALabelOrDescriptionStopsStartupNamingIt() {
        List<RagMode> modes = List.of(mode("NAIVE", "naive"), mode("PLAIN", "Plain", " ", 20, "dense"),
                mode("BARE", null, "Has a description.", 30, "dense"));

        assertThatThrownBy(() -> new RagModeRegistry(modes, STRATEGIES))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("RAG modes without a label or description: BARE, PLAIN");
    }

    /** Given in this order, LATE before ALSO_LATE: only the name tiebreak lists ALSO_LATE first. */
    @Test
    void modesAreListedByOrderThenName() {
        RagModeRegistry registry = new RagModeRegistry(List.of(mode("NAIVE", "Naive", "d", 10, "naive"),
                mode("LATE", "Late", "d", 30, "dense"), mode("ALSO_LATE", "Also late", "d", 30, "dense"),
                mode("EARLY", "Early", "d", 5, "dense")), STRATEGIES);

        assertThat(registry.list()).extracting(RagMode::name).containsExactly("EARLY", "NAIVE", "ALSO_LATE", "LATE");
    }

    private static RagMode mode(String name, String strategy) {
        return StubRagMode.of(name, strategy);
    }

    private static RagMode mode(String name, String label, String description, int order, String strategy) {
        return StubRagMode.of(name, label, description, order, strategy);
    }

}
