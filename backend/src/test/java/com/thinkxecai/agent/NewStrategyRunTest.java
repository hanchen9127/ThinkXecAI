package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RetrievalPlan;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.model.request.UpdateAgentRequest;
import com.thinkxecai.rag.mode.RetrievedContext;
import com.thinkxecai.service.AgentFacadeService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Scenario "A new strategy needs no runtime change" (roadmap step 12): a strategy and a mode that exist only
 * in this test are registered as beans, an agent stores the mode, and the unchanged runtime attaches that
 * strategy's results. Nothing in main code names them. Also the scenarios of a run using its agent's stored
 * mode (ADR 071).
 */
class NewStrategyRunTest extends ServiceTestSupport {

    @TestConfiguration
    static class TestOnlyRetrieval {

        @Bean
        RetrievalStrategy testFixedStrategy() {
            return new RetrievalStrategy() {
                @Override
                public String name() {
                    return "test-fixed";
                }

                @Override
                public List<RetrievedChunk> retrieve(RetrievalRequest request) {
                    return List.of(new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), request.kbIds().get(0),
                            "Canned section", "Found for: " + request.query() + ", k " + request.k(),
                            "canned.md", "Canned KB", 1, Provenance.dense(1)));
                }
            };
        }

        @Bean
        RagMode testFixedMode() {
            return new RagMode() {
                @Override
                public String name() {
                    return "TEST_FIXED";
                }

                @Override
                public String label() {
                    return "Test fixed";
                }

                @Override
                public String description() {
                    return "Returns one canned section.";
                }

                @Override
                public int order() {
                    return 90;
                }

                @Override
                public Set<String> strategies() {
                    return Set.of("test-fixed");
                }

                @Override
                public Optional<RetrievalPlan> plan(RagContext context) {
                    return Optional.of(new RetrievalPlan("test-fixed", 7));
                }

                @Override
                public List<ToolCallback> retrievalTools(RagContext context) {
                    return List.of();
                }

                @Override
                public String guidance(RagContext context) {
                    return "Test guidance.";
                }
            };
        }

    }

    @Autowired
    private AgentRunner runner;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @Autowired
    private AgentFacadeService agents;

    // Scenarios: A new strategy needs no runtime change; The stored mode decides the run
    @Test
    void aRunOfATestOnlyModeAttachesItsStrategysResults() {
        ScriptedChatModel model = new ScriptedChatModel().thenReply("Answer");
        when(chatClientRegistry.get("deepseek-chat")).thenReturn(ChatClient.builder(model).build());
        UUID agent = agentWithAKnowledgeBase();
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'TEST_FIXED' WHERE id = ?", agent);
        UUID session = insertChatSession(agent, "chat");

        runner.run(agent, session, ask(session, "Where?"), () -> false);

        List<Message> instructions = model.prompts.get(0).getInstructions();
        assertThat(instructions.get(0).getText()).endsWith("Test guidance.");
        assertThat(instructions.stream().filter(message -> message.getMessageType() == MessageType.USER)
                .map(Message::getText).toList())
                .containsExactly("""
                        Where?

                        Retrieved context:

                        [1] Canned section
                        (from: canned.md, knowledge base: Canned KB)
                        Found for: Where?, k 7""");
        verify(embeddingModel, never()).embed(anyString());
    }

    // Scenario: A changed mode applies to the next run
    @Test
    void aModeChangedThroughTheApiAppliesToTheNextRunInTheSameChat() {
        ScriptedChatModel model = new ScriptedChatModel().thenReply("First answer").thenReply("Second answer");
        when(chatClientRegistry.get("deepseek-chat")).thenReturn(ChatClient.builder(model).build());
        // Naive embeds the question; its knowledge base is empty, so it finds nothing and says so.
        when(embeddingModel.embed(anyString())).thenReturn(unitVector());
        UUID agent = agentWithAKnowledgeBase();
        UUID session = insertChatSession(agent, "chat");

        runner.run(agent, session, ask(session, "First?"), () -> false);
        UpdateAgentRequest change = new UpdateAgentRequest();
        change.setRagMode("TEST_FIXED");
        agents.updateAgent(agent, change);
        runner.run(agent, session, ask(session, "Second?"), () -> false);

        assertThat(model.prompts).hasSize(2);
        assertThat(lastUserText(model.prompts.get(0).getInstructions()))
                .endsWith(RetrievedContext.HEADING + "\n\n" + RetrievedContext.NO_MATCH);
        // Naive's guidance (ADR 069) closes the first system message.
        assertThat(model.prompts.get(0).getInstructions().get(0).getText())
                .endsWith("say so when they do not contain the answer.");
        assertThat(lastUserText(model.prompts.get(1).getInstructions())).endsWith("Found for: Second?, k 7");
        assertThat(model.prompts.get(1).getInstructions().get(0).getText()).endsWith("Test guidance.");
        verify(embeddingModel).embed("First?");
        verify(embeddingModel, never()).embed("Second?");
    }

    private UUID agentWithAKnowledgeBase() {
        UUID agent = insertAgent("Helper");
        UUID kb = insertKnowledgeBase("Docs");
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = ?::jsonb WHERE id = ?", "[\"" + kb + "\"]", agent);
        return agent;
    }

    private UUID ask(UUID session, String question) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, question);
    }

    private static String lastUserText(List<Message> instructions) {
        return instructions.stream().filter(message -> message.getMessageType() == MessageType.USER)
                .reduce((first, second) -> second).orElseThrow().getText();
    }

    /** bge-m3's 1024 dimensions; the knowledge base has no chunks, so where it points does not matter. */
    private static float[] unitVector() {
        float[] vector = new float[1024];
        vector[0] = 1f;
        return vector;
    }

}
