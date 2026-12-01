package com.thinkxecai.rag.retrieval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RetrievalStrategyRegistryTest {

    @Test
    void strategiesAreFoundByTheNameTheyGive() {
        RetrievalStrategy naive = strategy("naive");
        RetrievalStrategy other = strategy("other");

        RetrievalStrategyRegistry registry = new RetrievalStrategyRegistry(List.of(other, naive));

        assertThat(registry.get("naive")).isSameAs(naive);
        assertThat(registry.names()).containsExactly("naive", "other");
    }

    // Scenario: A duplicate strategy name stops startup
    @Test
    void aDuplicateNameStopsStartupNamingIt() {
        List<RetrievalStrategy> strategies = List.of(strategy("naive"), strategy("dense"), strategy("naive"));

        assertThatThrownBy(() -> new RetrievalStrategyRegistry(strategies))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Duplicate retrieval strategy names: naive");
    }

    @Test
    void aBlankNameStopsStartup() {
        assertThatThrownBy(() -> new RetrievalStrategyRegistry(List.of(strategy(" "))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Retrieval strategies without a name: ");
    }

    @Test
    void anUnknownNameIsRefusedNamingTheRegisteredOnes() {
        RetrievalStrategyRegistry registry = new RetrievalStrategyRegistry(List.of(strategy("naive")));

        assertThatThrownBy(() -> registry.get("hybrid"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown retrieval strategy: hybrid (registered: naive)");
    }

    private static RetrievalStrategy strategy(String name) {
        return new RetrievalStrategy() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public List<RetrievedChunk> retrieve(RetrievalRequest request) {
                return List.of();
            }
        };
    }

}
