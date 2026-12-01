package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RetrievalPlan;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievalRequest;
import com.thinkxecai.rag.retrieval.RetrievalStrategy;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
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
import org.springframework.test.context.TestPropertySource;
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
 * in this test are registered as beans, the run's mode is set to it, and the unchanged runtime attaches that
 * strategy's results. Nothing in main code names them.
 */
@TestPropertySource(properties = "thinkxecai.rag.mode=TEST_FIXED")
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

    @Test
    void aRunOfATestOnlyModeAttachesItsStrategysResults() {
        ScriptedChatModel model = new ScriptedChatModel().thenReply("Answer");
        when(chatClientRegistry.get("deepseek-chat")).thenReturn(ChatClient.builder(model).build());
        UUID agent = insertAgent("Helper");
        UUID kb = insertKnowledgeBase("Docs");
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = ?::jsonb WHERE id = ?", "[\"" + kb + "\"]", agent);
        UUID session = insertChatSession(agent, "chat");
        UUID question = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', 'Where?') RETURNING id", UUID.class, session);

        runner.run(agent, session, question, () -> false);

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

}
