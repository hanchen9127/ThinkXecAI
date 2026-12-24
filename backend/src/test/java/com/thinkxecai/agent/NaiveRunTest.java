package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.mode.RetrievedContext;
import com.thinkxecai.rag.retrieval.NaiveRetrieval;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.service.RetrievalLogService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static com.thinkxecai.common.LogAssertions.assertWarned;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A Naive run end to end below the HTTP layer (rag-modes and agent-runtime specs): the real runtime, Naive
 * mode and strategy, and chunks in the database; a scripted model and a mocked embedding model.
 */
@ExtendWith(OutputCaptureExtension.class)
class NaiveRunTest extends ServiceTestSupport {

    private static final String MODEL = "deepseek-flash";
    private static final BooleanSupplier NOT_STOPPED = () -> false;
    /** How long the embedding takes in the logged-run test, so its duration cannot be 0. */
    private static final int SLOW_EMBEDDING_MS = 50;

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

    @MockitoSpyBean
    private RetrievalLogService retrievalLog;

    private final ScriptedChatModel model = new ScriptedChatModel();
    private UUID agent;
    private UUID session;
    private UUID lastQuestion;

    @BeforeEach
    void agentAndSession() {
        when(chatClientRegistry.get(MODEL)).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming(MODEL)).thenReturn(ChatClient.builder(model).build());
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

    // Scenario: A failing retrieval leaves its notice (a section without provenance could not be listed)
    @Test
    void aSectionWithoutProvenanceEndsTheRunWithTheKnowledgeNoticeAndLogsNothing() {
        allow(insertKnowledgeBase("Product docs"));
        doReturn(List.of(new RetrievedChunk(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Setup", List.of(),
                "Run the init script.", "install.md", "Product docs", 1, null, null)))
                .when(naiveRetrieval).retrieve(any());
        userSays("Hello");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo(AgentNotices.KNOWLEDGE_UNAVAILABLE);
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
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

    // Scenario: The chat shows the usual notice (knowledge-retrieval, ADR 078)
    @Test
    void aMismatchedEmbeddingIdentityEndsTheRunWithTheUsualNoticeAndNoLogRow(CapturedOutput output) {
        UUID docs = knowledgeBase("Product docs", "install.md", "Database setup", "Run the init script.", 0.1f);
        jdbcTemplate.update("UPDATE knowledge_base SET embedding_digest = 'sha256:old' WHERE id = ?", docs);
        allow(docs);
        userSays("How do I install it?");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        verify(embeddingModel, never()).embed(anyString());
        assertThat(lastContent()).isEqualTo("The agent could not finish this request: knowledge search is not available.");
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
        assertWarned(output, "Search refused: knowledge base Product docs (" + docs + ")",
                "digest recorded sha256:old, current sha256:test");
    }

    // Scenario: An earlier knowledge base is kept but not searched (its search half, ADR 078)
    @Test
    void aKnowledgeBaseWithChunksFromBeforeIdentitiesIsNotSearched() {
        UUID docs = knowledgeBase("Product docs", "install.md", "Database setup", "Run the init script.", 0.1f);
        jdbcTemplate.update("""
                UPDATE knowledge_base SET embedding_provider = NULL, embedding_model = NULL, embedding_digest = NULL,
                       embedding_dimensions = NULL, embedding_input = NULL
                WHERE id = ?""", docs);
        allow(docs);
        userSays("How do I install it?");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo("The agent could not finish this request: knowledge search is not available.");
        assertThat(countRows("chunk_bge_m3", "kb_id = ?", docs)).isEqualTo(1);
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
        // retrieval-log: the row names the question the sections were attached to
        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.triggerMessageId()).isEqualTo(lastQuestion);
            assertThat(row.query()).isEqualTo("Second question");
        });
    }

    // Scenario: The answered question carries the context (retrieval-log: the first question's run, with a second
    // one queued, names the first)
    @Test
    void aRunForAnEarlierQuestionNamesThatQuestionAndNotTheQueuedOne() {
        allow(insertKnowledgeBase("Product docs"));
        userSays("First question");
        UUID first = lastQuestion;
        userSays("Second question");
        model.thenReply("First answer");

        runner.run(agent, session, first, NOT_STOPPED);

        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.triggerMessageId()).isEqualTo(first);
            assertThat(row.query()).isEqualTo("First question");
        });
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

    // Scenario: A Naive run is logged
    @Test
    void aNaiveRunWritesOneRowWithEverythingItRetrieved() {
        UUID policies = knowledgeBase("Store policies", "returns.md", "Return window", "Returns are accepted for 30 days.", 0.1f);
        section(policies, "returns.md", "Refunds to the original card", "Refunds go back to the card used.", 0.2f);
        UUID shipping = knowledgeBase("Shipping guide", "shipping.md", "Delivery times", "Orders arrive in 3 days.", 0.3f);
        allow(policies, shipping);
        userSays("How many days do I have to return an item?");
        model.thenReply("30 days.");
        when(embeddingModel.embed(anyString())).thenAnswer(invocation -> {
            Thread.sleep(SLOW_EMBEDDING_MS);
            return vector(10, 1f);
        });

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.sessionId()).isEqualTo(session);
            assertThat(row.triggerMessageId()).isEqualTo(lastQuestion);
            assertThat(row.kind()).isEqualTo(RetrievalLogEntry.Kind.RETRIEVAL);
            assertThat(row.mode()).isEqualTo("NAIVE");
            assertThat(row.strategy()).isEqualTo("naive");
            assertThat(row.query()).isEqualTo("How many days do I have to return an item?");
            assertThat(row.kbIds()).containsExactly(policies, shipping);
            assertThat(row.filters().isEmpty()).isTrue();
            assertThat(row.chunks()).extracting(RetrievedChunk::title)
                    .containsExactly("Return window", "Refunds to the original card", "Delivery times");
            assertThat(row.chunks()).extracting(RetrievedChunk::kbName)
                    .containsExactly("Store policies", "Store policies", "Shipping guide");
            assertThat(row.chunks().get(1).content()).isEqualTo("Refunds go back to the card used.");
            assertThat(row.chunks().get(1).documentName()).isEqualTo("returns.md");
            assertThat(row.durationMs()).isGreaterThanOrEqualTo(SLOW_EMBEDDING_MS);
            assertThat(row.toolMessageId()).isNull();
            assertThat(row.toolName()).isNull();
            assertThat(row.recordIds()).isNull();
        });
    }

    // Scenario: Naive's provenance
    @Test
    void naivesSecondSectionHasDenseRankTwoAndNoOtherStage() {
        UUID policies = knowledgeBase("Store policies", "returns.md", "Return window", "30 days.", 0.1f);
        section(policies, "returns.md", "Refunds to the original card", "To the card.", 0.2f);
        allow(policies);
        userSays("Question");
        model.thenReply("Answer");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        RetrievedChunk second = retrievalLog.listBySession(session).get(0).chunks().get(1);
        assertThat(second.rank()).isEqualTo(2);
        assertThat(second.provenance()).isEqualTo(new Provenance(2, null, null, null));
    }

    // Scenario: No matching sections
    @Test
    void aRetrievalWithoutSectionsIsLoggedWithAnEmptyList() {
        UUID empty = insertKnowledgeBase("Empty");
        allow(empty);
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.chunks()).isEmpty();
            assertThat(row.kbIds()).containsExactly(empty);
        });
    }

    // Scenario: An agent without knowledge bases (nothing is logged)
    @Test
    void anAgentWithoutKnowledgeBasesLogsNothing() {
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    // Scenario: A stopped queued run does not retrieve (nothing is logged)
    @Test
    void aRunStoppedBeforeItStartsLogsNothing() {
        allow(insertKnowledgeBase("Product docs"));
        userSays("Hello");

        runner.run(agent, session, lastQuestion, () -> true);

        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    // Scenario: The embedding service is down (nothing is logged)
    @Test
    void aFailedRetrievalLogsNothingAndKeepsItsNotice() {
        allow(insertKnowledgeBase("Product docs"));
        when(embeddingModel.embed(anyString())).thenThrow(new IllegalStateException("Connection refused"));
        userSays("Hello");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
        assertThat(lastContent()).isEqualTo("The agent could not finish this request: knowledge search is not available.");
    }

    // Scenario: The log row cannot be written
    @Test
    void aRowThatCannotBeWrittenEndsTheRunWithTheUnexpectedNotice() {
        allow(knowledgeBase("Product docs", "install.md", "Database setup", "Run the init script.", 0.1f));
        doThrow(new DataAccessResourceFailureException("database is gone")).when(retrievalLog).record(any());
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent()).isEqualTo("The agent could not finish this request: an unexpected error occurred.");
    }

    // Scenario: The session is deleted during the retrieval
    @Test
    void aSessionDeletedDuringTheRetrievalEndsTheRunQuietly() {
        allow(knowledgeBase("Product docs", "install.md", "Database setup", "Run the init script.", 0.1f));
        when(embeddingModel.embed(anyString())).thenAnswer(invocation -> {
            jdbcTemplate.update("DELETE FROM chat_session WHERE id = ?", session);
            return vector(10, 1f);
        });
        userSays("Hello");
        model.thenReply("Hi");

        runner.run(agent, session, lastQuestion, NOT_STOPPED);

        assertThat(model.prompts).isEmpty();
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
        assertThat(countRows("chat_message", "session_id = ?", session)).isZero();
        verify(retrievalLog).record(any());
        verify(publisher, never()).publish(any(), any());
    }

    // Scenarios: The document is deleted afterwards; The metadata changes afterwards
    @Test
    void aDocumentDeletedAfterTheRunLeavesItsRowUnchanged() {
        UUID kb = knowledgeBase("Store policies", "returns.md", "Return window", "Returns are accepted for 30 days.", 0.1f);
        jdbcTemplate.update("UPDATE document SET source_metadata = '{\"doc_type\": \"policy\"}' WHERE kb_id = ?", kb);
        allow(kb);
        userSays("Question");
        model.thenReply("Answer");
        runner.run(agent, session, lastQuestion, NOT_STOPPED);
        List<RetrievedChunk> before = retrievalLog.listBySession(session).get(0).chunks();

        jdbcTemplate.update("DELETE FROM document WHERE kb_id = ?", kb);
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE id = ?", kb);

        List<RetrievedChunk> after = retrievalLog.listBySession(session).get(0).chunks();
        assertThat(after).isEqualTo(before);
        assertThat(after).singleElement().satisfies(chunk -> {
            assertThat(chunk.title()).isEqualTo("Return window");
            assertThat(chunk.content()).isEqualTo("Returns are accepted for 30 days.");
            assertThat(chunk.documentName()).isEqualTo("returns.md");
            assertThat(chunk.kbName()).isEqualTo("Store policies");
            assertThat(chunk.rank()).isEqualTo(1);
            assertThat(chunk.provenance()).isEqualTo(Provenance.dense(1));
            assertThat(chunk.metadata().docType()).isEqualTo("policy");
        });
    }

    /** Another section in {@code kb}, in a new document named {@code document}, at distance {@code offset}. */
    private void section(UUID kb, String document, String title, String content, float offset) {
        UUID doc = insertDocument(kb, document);
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content)
                .embedding(vector(10, 1f, 11, offset)).build());
        recordTestIdentity(kb);
    }

    /** A knowledge base with one document and one section at distance {@code offset} from the query. */
    private UUID knowledgeBase(String name, String document, String title, String content, float offset) {
        UUID kb = insertKnowledgeBase(name);
        UUID doc = insertDocument(kb, document);
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content)
                .embedding(vector(10, 1f, 11, offset)).build());
        recordTestIdentity(kb);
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
