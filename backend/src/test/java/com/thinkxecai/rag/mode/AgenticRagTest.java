package com.thinkxecai.rag.mode;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.AskUserTool;
import com.thinkxecai.rag.tool.KnowledgeTools;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** The Agentic mode's own rules (rag-modes and agent-runtime specs): its startup checks, tools and guidance. */
class AgenticRagTest {

    private final KnowledgeTools tools = mock(KnowledgeTools.class);

    // Scenario: A model-call limit above the step cap
    @Test
    void aModelCallLimitOutsideTwoToTwentyStopsStartupNamingTheSetting() {
        assertThatThrownBy(() -> new AgenticRag(tools, new ObjectMapper(), 21, 30)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.agentic.max-model-calls must be between 2 and 20, got 21");
        assertThatThrownBy(() -> new AgenticRag(tools, new ObjectMapper(), 1, 30))
                .hasMessageStartingWith("thinkxecai.rag.agentic.max-model-calls");
        assertThat(new AgenticRag(tools, new ObjectMapper(), 20, 30).limits()).contains(new RunLimits(20, 30));
        assertThat(new AgenticRag(tools, new ObjectMapper(), 2, 30).limits()).contains(new RunLimits(2, 30));
    }

    // Scenario: No tool calls
    @Test
    void aToolCallLimitBelowOneStopsStartupNamingTheSetting() {
        assertThatThrownBy(() -> new AgenticRag(tools, new ObjectMapper(), 12, 0)).isInstanceOf(IllegalStateException.class)
                .hasMessage("thinkxecai.rag.agentic.max-tool-calls must be at least 1, got 0");
        assertThat(new AgenticRag(tools, new ObjectMapper(), 12, 1).limits()).contains(new RunLimits(12, 1));
    }

    @Test
    void itPlansNoRetrievalOffersPacksAndIsListedAfterHybrid() {
        AgenticRag mode = new AgenticRag(tools, new ObjectMapper(), 12, 30);
        RagContext withKnowledge = new RagContext(List.of(UUID.randomUUID()));

        assertThat(mode.name()).isEqualTo("AGENTIC");
        assertThat(mode.label()).isEqualTo("Agentic");
        assertThat(mode.order()).isEqualTo(30);
        assertThat(mode.strategies()).containsExactly("hybrid");
        assertThat(mode.plan(withKnowledge)).isEmpty();
        assertThat(mode.offersDataToolPacks()).isTrue();
        assertThat(mode.keepsConditions()).isTrue();
        assertThat(mode.guidance(withKnowledge)).isEqualTo(AgenticRag.SEARCH_GUIDANCE + "\n\n"
                + AgenticRag.EVIDENCE_GUIDANCE);
        assertThat(mode.guidance(new RagContext(List.of()))).isEqualTo(AgenticRag.EVIDENCE_GUIDANCE);
    }

    @Test
    void theFixedPipelinesHaveNoLimitsButTheStepCap() {
        assertThat(new NaiveRag(3).limits()).isEmpty();
        assertThat(new HybridRag(10).limits()).isEmpty();
    }

    // Scenario: Offered in Agentic
    @Test
    void askUserIsOfferedWithOrWithoutKnowledgeBases() {
        AgenticRag mode = new AgenticRag(tools, new ObjectMapper(), 12, 30);

        assertThat(mode.retrievalTools(new RagContext(List.of())))
                .extracting(tool -> tool.getToolDefinition().name()).containsExactly(AskUserTool.NAME);
        assertThat(mode.retrievalTools(new RagContext(List.of(UUID.randomUUID()))))
                .extracting(tool -> tool.getToolDefinition().name()).endsWith(AskUserTool.NAME);
    }

    @Test
    void theFixedPipelinesKeepNoConditions() {
        assertThat(new NaiveRag(3).keepsConditions()).isFalse();
        assertThat(new HybridRag(10).keepsConditions()).isFalse();
    }

    // Scenario: The rules tell the model to ask and not to use cleared ids
    @Test
    void theRulesOfEvidenceSayToAskWithAskUserAndNotToUseClearedIds() {
        assertThat(AgenticRag.EVIDENCE_GUIDANCE)
                .contains("then ask the user for it with ask_user instead of guessing.")
                .contains("Do not use an id the conditions list as cleared.");
    }

}
