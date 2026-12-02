package com.thinkxecai.service;

import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.model.entity.RagModeCountEntity;
import com.thinkxecai.rag.mode.NaiveRag;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.service.impl.RagModeCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The startup check of stored RAG modes (ADR 070, 071), with the mapper stubbed: a failing check is tested as a
 * constructor call, not by starting a context meant to fail. Only Naive is registered.
 */
class RagModeCatalogTest {

    private static final RagModeRegistry ONLY_NAIVE = new RagModeRegistry(List.of(new NaiveRag(3)),
            new RetrievalStrategyRegistry(List.of(new RetrievalStrategy() {
                @Override
                public String name() {
                    return "naive";
                }

                @Override
                public List<RetrievedChunk> retrieve(RetrievalRequest request) {
                    return List.of();
                }
            })));

    private final AgentMapper mapper = mock(AgentMapper.class);

    // Scenario: An agent stores a removed mode
    @Test
    void anAgentStoringAnUnregisteredModeStopsStartupNamingItAndItsAgents() {
        stored("'NAIVE'::text", new RagModeCountEntity("HYBRID", 1), new RagModeCountEntity("NAIVE", 4),
                new RagModeCountEntity("OLD", 2));

        assertThatThrownBy(() -> new RagModeCatalog(mapper, ONLY_NAIVE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unregistered RAG modes in the database: HYBRID (1 agent), OLD (2 agents); "
                        + "registered: NAIVE");
    }

    @Test
    void anUnregisteredColumnDefaultStopsStartup() {
        stored("'HYBRID'::text");

        assertThatThrownBy(() -> new RagModeCatalog(mapper, ONLY_NAIVE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unregistered RAG modes in the database: HYBRID (the default for new agents); "
                        + "registered: NAIVE");
    }

    @Test
    void aColumnWithoutATextDefaultStopsStartup() {
        stored(null);
        assertThatThrownBy(() -> new RagModeCatalog(mapper, ONLY_NAIVE))
                .hasMessage("agent.rag_mode needs a text default naming a RAG mode, found: null");

        stored("upper('naive')");
        assertThatThrownBy(() -> new RagModeCatalog(mapper, ONLY_NAIVE))
                .hasMessage("agent.rag_mode needs a text default naming a RAG mode, found: upper('naive')");
    }

    // Scenario: Only registered modes are stored
    @Test
    void registeredModesStartAndTheColumnDefaultIsTheDefaultMode() {
        stored("'NAIVE'::text", new RagModeCountEntity("NAIVE", 4));

        assertThat(new RagModeCatalog(mapper, ONLY_NAIVE).defaultMode()).isEqualTo("NAIVE");
    }

    @Test
    void aDefaultWithoutACastIsReadToo() {
        stored("'NAIVE'");

        assertThat(new RagModeCatalog(mapper, ONLY_NAIVE).defaultMode()).isEqualTo("NAIVE");
    }

    private void stored(String columnDefault, RagModeCountEntity... counts) {
        when(mapper.selectRagModeColumnDefault()).thenReturn(columnDefault);
        when(mapper.countByRagMode()).thenReturn(List.of(counts));
    }

}
