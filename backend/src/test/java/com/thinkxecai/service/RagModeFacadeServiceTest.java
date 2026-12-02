package com.thinkxecai.service;

import com.thinkxecai.model.vo.RagModeVO;
import com.thinkxecai.rag.mode.NaiveRag;
import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.rag.mode.RetrievalPlan;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.service.impl.RagModeCatalog;
import com.thinkxecai.service.impl.RagModeFacadeServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagModeFacadeServiceTest extends ServiceTestSupport {

    @Autowired
    private RagModeFacadeService service;

    // Scenario: Naive is the only and default mode
    @Test
    void theApplicationListsNaiveAloneAsTheDefault() {
        assertThat(service.listRagModes()).containsExactly(new RagModeVO("NAIVE", "Naive",
                "Searches your knowledge bases with each question, then answers.", true));
    }

    // Scenario: Modes are listed by their order
    @Test
    void aModeWithALowerOrderIsListedFirstAndOnlyTheColumnDefaultIsMarked() {
        RetrievalStrategy naiveStrategy = new RetrievalStrategy() {
            @Override
            public String name() {
                return "naive";
            }

            @Override
            public List<RetrievedChunk> retrieve(RetrievalRequest request) {
                return List.of();
            }
        };
        RagModeRegistry registry = new RagModeRegistry(List.of(new NaiveRag(3), simpleMode()),
                new RetrievalStrategyRegistry(List.of(naiveStrategy)));
        RagModeCatalog catalog = mock(RagModeCatalog.class);
        when(catalog.defaultMode()).thenReturn("NAIVE");

        List<RagModeVO> listed = new RagModeFacadeServiceImpl(registry, catalog).listRagModes();

        // The default is listed second, so marking the first mode listed would fail here.
        assertThat(listed).extracting(RagModeVO::getName, RagModeVO::getIsDefault)
                .containsExactly(tuple("SIMPLE", false), tuple("NAIVE", true));
    }

    private static RagMode simpleMode() {
        return new RagMode() {
            @Override
            public String name() {
                return "SIMPLE";
            }

            @Override
            public String label() {
                return "Simple";
            }

            @Override
            public String description() {
                return "Listed first.";
            }

            @Override
            public int order() {
                return 5;
            }

            @Override
            public Set<String> strategies() {
                return Set.of();
            }

            @Override
            public Optional<RetrievalPlan> plan(RagContext context) {
                return Optional.empty();
            }

            @Override
            public List<ToolCallback> retrievalTools(RagContext context) {
                return List.of();
            }

            @Override
            public String guidance(RagContext context) {
                return "";
            }
        };
    }

}
