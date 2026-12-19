package com.thinkxecai.service;

import com.thinkxecai.model.vo.RagModeVO;
import com.thinkxecai.rag.mode.NaiveRag;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.rag.mode.StubRagMode;
import com.thinkxecai.rag.retrieval.StubRetrievalStrategy;
import com.thinkxecai.service.impl.RagModeCatalog;
import com.thinkxecai.service.impl.RagModeFacadeServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagModeFacadeServiceTest extends ServiceTestSupport {

    @Autowired
    private RagModeFacadeService service;

    // Scenarios: The mode list (Naive, Hybrid, Agentic; only Hybrid the default); Only Agentic offers packs
    @Test
    void theApplicationListsNaiveHybridAndAgenticWithHybridAsTheDefault() {
        assertThat(service.listRagModes()).containsExactly(
                new RagModeVO("NAIVE", "Naive",
                        "Searches your knowledge bases with each question, then answers.", false, false),
                new RagModeVO("HYBRID", "Hybrid", "Searches by meaning and by keywords with each question, "
                        + "re-ranks what it finds, then answers.", true, false),
                new RagModeVO("AGENTIC", "Agentic",
                        "Searches, reads and looks up records by itself, as often as it needs, before it answers.",
                        false, true));
    }

    // Scenario: Modes are listed by their order
    @Test
    void aModeWithALowerOrderIsListedFirstAndOnlyTheColumnDefaultIsMarked() {
        // SIMPLE sorts after NAIVE by name, so only its order lists it first.
        RagModeRegistry registry = new RagModeRegistry(
                List.of(new NaiveRag(3), StubRagMode.of("SIMPLE", "Simple", "Listed first.", 5, "naive")),
                StubRetrievalStrategy.registryOf("naive"));
        RagModeCatalog catalog = mock(RagModeCatalog.class);
        when(catalog.defaultMode()).thenReturn("NAIVE");

        List<RagModeVO> listed = new RagModeFacadeServiceImpl(registry, catalog).listRagModes();

        // The default is listed second, so marking the first mode listed would fail here.
        assertThat(listed).extracting(RagModeVO::getName, RagModeVO::getIsDefault)
                .containsExactly(tuple("SIMPLE", false), tuple("NAIVE", true));
    }

}
