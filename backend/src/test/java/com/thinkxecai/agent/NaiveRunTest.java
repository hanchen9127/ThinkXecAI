package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.mode.RetrievedContext;
import com.thinkxecai.rag.retrieval.NaiveRetrieval;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A Naive run end to end below the HTTP layer (rag-modes and agent-runtime specs): the real runtime, Naive
 * mode and strategy, and chunks in the database; a scripted model and a mocked embedding model.
 * <p>
 * Vectors live on dimensions 10 and 11, away from NaiveRetrievalTest's crowded query point: rolled-back rows
 * stay in the HNSW index until VACUUM (see that test).
 */
class NaiveRunTest extends ServiceTestSupport {

    private static final String MODEL = "deepseek-chat";
    private static final BooleanSupplier NOT_STOPPED = () -> false;

    @Autowired
    private AgentRunner runner;

    @Autowired
    private ChunkMapper chunkMapper;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoSpyBean
    private NaiveRetrieval naiveRetrieval;

    private final ScriptedChatModel model = new ScriptedChatModel();
    private UUID agent;
    private UUID session;
    private UUID lastQuestion;

    @BeforeEach
    void agentAndSession() {
        when(chatClientRegistry.get(MODEL)).thenReturn(ChatClient.builder(model).build());
        when(embeddingModel.embed(anyString())).thenReturn(vector(10, 1f));
        agent = insertAgent("Helper");
        session = insertChatSession(agent, "chat");
    }

    // Scenarios: One retrieval before the first model call; An existing agent runs as Naive
    @Test
    void anAgentRetrievesOnceWithItsQuestionBeforeTheFirstModelCall() {
        UUID docs = knowledgeBase("Product docs", "install.md", "Database setup", "Run the init script.", 0.1f);
        UUID ops = knowledgeBase("Ops notes", "network.md", "Ports", "It listens on 5433.", 0.2f);
        allow(docs, ops);
        userSays("How do I install it?");
        model.thenCall("", call("a", "getDate", "{}"))
                .thenCall("", call("b", "getCity", "{}"))
                .thenReply("Run the init script.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        verify(embeddingModel, times(1)).embed(anyString());
        verify(embeddingModel).embed("How do I install it?");
        assertThat(model.prompts).hasSize(3);
        assertThat(lastUserText(model.prompts.get(0))).isEqualTo(
                RetrievedContext.attach("How do I install it?", List.of())
                        .replace(RetrievedContext.NO_MATCH, """
                                [1] Database setup
                                (from: install.md, knowledge base: Product docs)
                                Run the init script.

                                [2] Ports
                                (from: network.md, knowledge base: Ops notes)
                                It listens on 5433."""));
        assertThat(lastContent()).isEqualTo("Run the init script.");
    }

    // Scenario: The stored question is unchanged
    @Test
    void theStoredQuestionIsUnchangedAndNoMessageHoldsTheContext() {
        allow(knowledgeBase("Product docs", "install.md", "Database setup", "Run the init script.", 0.1f));
        userSays("How do I install it?");
        model.thenReply("Run the init script.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(jdbcTemplate.queryForList("SELECT content FROM chat_message WHERE session_id = ? ORDER BY created_at",
                String.class, session)).containsExactly("How do I install it?", "Run the init script.");
        assertThat(lastUserText(model.prompts.get(0))).contains(RetrievedContext.HEADING);
    }

    // Scenario: No knowledge bases, no retrieval
    @Test
    void anAgentWithoutKnowledgeBasesRetrievesNothing() {
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        verify(embeddingModel, never()).embed(anyString());
        assertThat(lastUserText(model.prompts.get(0))).isEqualTo("Hello");
    }

    // Scenario: No match is said
    @Test
    void aKnowledgeBaseWithoutSectionsGetsTheNoMatchBlock() {
        allow(insertKnowledgeBase("Empty"));
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(lastUserText(model.prompts.get(0))).isEqualTo(RetrievedContext.attach("Hello", List.of()));
    }

    // Scenarios: Every allowed knowledge base is searched; A deleted knowledge base is not searched;
    // A knowledge base outside the agent's list is not searched
    @Test
    void onlyTheAgentsRemainingKnowledgeBasesAreSearched() {
        UUID first = knowledgeBase("First", "a.md", "First section", "A.", 0.3f);
        UUID second = knowledgeBase("Second", "b.md", "Second section", "B.", 0.4f);
        knowledgeBase("Not allowed", "c.md", "Nearest section", "C.", 0.0f);
        allow(first, UUID.randomUUID(), second);
        userSays("Question");
        model.thenReply("Answer");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(lastUserText(model.prompts.get(0)))
                .contains("[1] First section", "[2] Second section")
                .doesNotContain("Nearest section");
    }

    // Scenario: A deleted knowledge base is not searched (the agent still lists its id, as a row deleted outside the
    // API would leave it; the API also removes it from every agent, ADR 014)
    @Test
    void anAgentWhoseOnlyKnowledgeBaseWasDeletedSearchesNothing() {
        UUID gone = knowledgeBase("Gone", "gone.md", "Gone section", "Gone.", 0.1f);
        allow(gone);
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE id = ?", gone);
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        verify(embeddingModel, never()).embed(anyString());
        assertThat(lastUserText(model.prompts.get(0))).isEqualTo("Hello");
        assertThat(model.prompts.get(0).getInstructions().get(0).getText()).endsWith("You have no knowledge bases.");
    }

    // Scenario: A failing retrieval leaves its notice (a strategy's unusable result counts as a failure)
    @Test
    void aStrategyReturningNoListEndsTheRunWithTheKnowledgeNotice() {
        allow(insertKnowledgeBase("Product docs"));
        doReturn(null).when(naiveRetrieval).retrieve(any());
        userSays("Hello");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo(AgentNotices.KNOWLEDGE_UNAVAILABLE);
    }

    // Scenarios: The guidance replaces the knowledge tool instruction; The list ends with the mode's guidance
    @Test
    void theKnowledgeBaseListEndsWithNaivesGuidance() {
        UUID kb = insertKnowledgeBase("Product docs");
        allow(kb);
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        String system = model.prompts.get(0).getInstructions().get(0).getText();
        assertThat(system).endsWith("Your knowledge bases:\n- " + kb + ": Product docs\n"
                + "Sections retrieved from these knowledge bases for the current question are attached to it under "
                + "\"Retrieved context:\". Use them where they apply, and say so when they do not contain the answer.");
        assertThat(system).doesNotContain("KnowledgeTool");
    }

    // Scenarios: The model cannot search on its own; The old knowledge tool is an unknown tool
    @Test
    void theOldKnowledgeToolIsNotOfferedAndACallToItIsAnUnknownTool() {
        allow(insertKnowledgeBase("Product docs"));
        userSays("Search it.");
        model.thenCall("", call("k", "KnowledgeTool", "{\"kbsId\":\"x\",\"query\":\"setup\"}")).thenReply("Done.");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts.get(0).getOptions()).isInstanceOfSatisfying(ToolCallingChatOptions.class, options ->
                assertThat(options.getToolCallbacks()).extracting(callback -> callback.getToolDefinition().name())
                        .doesNotContain("KnowledgeTool"));
        assertThat(jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE session_id = ? AND role = 'tool'",
                String.class, session)).isEqualTo("\"Unknown tool: KnowledgeTool. Use only the tools you were given.\"");
        verify(embeddingModel, times(1)).embed(anyString());
    }

    // Scenarios: The embedding service is down; A failing retrieval leaves its notice
    @Test
    void aFailingRetrievalEndsTheRunWithItsNoticeBeforeAnyModelCall() {
        allow(insertKnowledgeBase("Product docs"));
        when(embeddingModel.embed(anyString())).thenThrow(new IllegalStateException("Connection refused"));
        userSays("Hello");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo("The agent could not finish this request: knowledge search is not available.");
        assertThat(jdbcTemplate.queryForObject("SELECT metadata::text FROM chat_message WHERE session_id = ? "
                + "ORDER BY created_at DESC LIMIT 1", String.class, session)).isNull();
    }

    // Scenario: The answered question carries the context
    @Test
    void onlyTheAnsweredQuestionCarriesTheContext() {
        allow(insertKnowledgeBase("Product docs"));
        // the queued order (ADR 042): the second question was sent while the first run worked, so it is stored
        // before the first answer; its run gets it last (ADR 046), and only it carries the context
        userSays("First question");
        userSays("Second question");
        jdbcTemplate.update("INSERT INTO chat_message (session_id, role, content) VALUES (?, 'assistant', 'First answer')",
                session);
        model.thenReply("Second answer");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        List<Message> conversation = model.prompts.get(0).getInstructions();
        assertThat(conversation).extracting(Message::getMessageType)
                .containsExactly(MessageType.SYSTEM, MessageType.USER, MessageType.ASSISTANT, MessageType.USER);
        assertThat(conversation.get(1).getText()).isEqualTo("First question");
        assertThat(conversation.get(2).getText()).isEqualTo("First answer");
        assertThat(conversation.get(3).getText()).startsWith("Second question\n\n" + RetrievedContext.HEADING);
        verify(embeddingModel).embed("Second question");
    }

    // Scenario: A stopped queued run does not retrieve
    @Test
    void aRunStoppedBeforeItStartsMakesNoRetrieval() {
        allow(insertKnowledgeBase("Product docs"));
        userSays("Hello");

        runner.run(agent, session, lastQuestion, () -> true);

        verify(embeddingModel, never()).embed(anyString());
        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo(AgentNotices.STOPPED);
    }

    // Scenario: A stop during the retrieval ends the run
    @Test
    void aStopDuringTheRetrievalEndsTheRunBeforeTheFirstModelCall() {
        allow(insertKnowledgeBase("Product docs"));
        AtomicBoolean stopped = new AtomicBoolean();
        when(embeddingModel.embed(anyString())).thenAnswer(invocation -> {
            stopped.set(true);
            return vector(10, 1f);
        });
        userSays("Hello");

        runner.run(agent, session, lastQuestion, stopped::get);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo(AgentNotices.STOPPED);
    }

    // Scenario: Twenty steps remain after the retrieval
    @Test
    void theRetrievalIsNotAStep() {
        allow(insertKnowledgeBase("Product docs"));
        userSays("Keep going.");
        for (int i = 0; i < AgentLimits.MAX_STEPS; i++) {
            model.thenCall("", call("d" + i, "getDate", "{}"));
        }

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).hasSize(AgentLimits.MAX_STEPS);
        assertThat(lastContent()).isEqualTo(AgentNotices.MAX_STEPS);
    }

    /** A knowledge base with one document and one section at distance {@code offset} from the query. */
    private UUID knowledgeBase(String name, String document, String title, String content, float offset) {
        UUID kb = insertKnowledgeBase(name);
        UUID doc = insertDocument(kb, document);
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content)
                .embedding(vector(10, 1f, 11, offset)).build());
        return kb;
    }

    private void allow(UUID... kbIds) {
        String json = "[" + String.join(", ", Arrays.stream(kbIds).map(id -> "\"" + id + "\"").toList()) + "]";
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = ?::jsonb WHERE id = ?", json, agent);
    }

    private void userSays(String text) {
        lastQuestion = jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, text);
    }

    private String lastContent() {
        List<String> contents = jdbcTemplate.queryForList(
                "SELECT content FROM chat_message WHERE session_id = ? ORDER BY created_at", String.class, session);
        return contents.get(contents.size() - 1);
    }

    private static String lastUserText(Prompt prompt) {
        List<Message> users = prompt.getInstructions().stream()
                .filter(message -> message.getMessageType() == MessageType.USER)
                .toList();
        return users.get(users.size() - 1).getText();
    }

    /** A 1024-dimension vector from (dimension, value) pairs; all other entries are 0. */
    private static float[] vector(Object... dimensionValuePairs) {
        float[] v = new float[1024];
        for (int i = 0; i < dimensionValuePairs.length; i += 2) {
            v[(int) dimensionValuePairs[i]] = (float) dimensionValuePairs[i + 1];
        }
        return v;
    }

}
