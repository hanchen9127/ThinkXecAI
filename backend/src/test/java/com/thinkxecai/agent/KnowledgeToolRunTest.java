package com.thinkxecai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.mode.RagContext;
import com.thinkxecai.rag.mode.RagMode;
import com.thinkxecai.rag.mode.RetrievalPlan;
import com.thinkxecai.rag.retrieval.Reranker;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import com.thinkxecai.service.RetrievalLogService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Knowledge tool calls through the real runtime (retrieval-log and agent-runtime specs): a mode that exists only in
 * tests offers the four tools, a scripted model calls them, and each call that returned a search or read is logged
 * with its saved tool message.
 */
@Import(KnowledgeToolRunTest.Modes.class)
@TestPropertySource(properties = {"thinkxecai.rag.hybrid.k=10", "thinkxecai.rag.hybrid.rerank-candidates=20"})
class KnowledgeToolRunTest extends ServiceTestSupport {

    static final String MODE = "TEST_KNOWLEDGE";

    @Autowired
    private AgentRunner runner;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private RetrievalLogService retrievalLog;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    @MockitoBean
    private GeneratedMessagePublisher publisher;

    @MockitoBean
    private EmbeddingModel embeddingModel;

    @MockitoBean
    private Reranker reranker;

    private final ScriptedChatModel model = new ScriptedChatModel();
    private UUID agent;
    private UUID session;
    private UUID docs;
    private UUID other;
    private UUID guide;
    private UUID manual;

    @BeforeEach
    void anAgentOfTheTestMode() {
        when(chatClientRegistry.get("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(embeddingModel.embed(anyString())).thenReturn(unitVector(0f));
        when(reranker.rerank(anyString(), any(), anyInt())).thenAnswer(call ->
                ((List<RetrievedChunk>) call.getArgument(1)).stream().limit(call.<Integer>getArgument(2)).toList());
        docs = insertKnowledgeBase("Docs");
        other = insertKnowledgeBase("Other");
        guide = insertDocument(docs, "retry-guide.md");
        for (int i = 1; i <= 3; i++) {
            section(docs, guide, i, "Step " + i, "Retry step " + i + ".");
        }
        manual = insertDocument(docs, "manual.md");
        for (int i = 1; i <= 31; i++) {
            section(docs, manual, i, "Part " + i, "Manual part " + i + ".");
        }
        UUID secret = insertDocument(other, "secret.md");
        section(other, secret, 1, "Secret", "Retry secret.");
        recordTestIdentity(docs);
        recordTestIdentity(other);
        agent = insertAgent("Researcher");
        jdbcTemplate.update("UPDATE agent SET rag_mode = ?, allowed_kbs = ?::jsonb WHERE id = ?", MODE,
                "[\"" + docs + "\"]", agent);
        session = insertChatSession(agent, "chat");
    }

    // Scenarios: A search (logged); A search row; The knowledge bases come from the run
    @Test
    void aSearchIsLoggedWithItsToolMessageOverTheRunsKnowledgeBasesOnly() {
        model.thenCall("", call("c1", KnowledgeTools.SEARCH, "{\"query\": \"retry\"}")).thenReply("Answer");
        UUID question = ask();

        runner.run(agent, session, question, () -> false);

        assertThat(offeredTools()).contains(KnowledgeTools.SEARCH, KnowledgeTools.NEIGHBOURS, KnowledgeTools.DOCUMENT,
                KnowledgeTools.DOCUMENTS);
        UUID toolMessage = toolMessageIds().get(0);
        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.kind()).isEqualTo(RetrievalLogEntry.Kind.KNOWLEDGE_TOOL);
            assertThat(row.mode()).isEqualTo(MODE);
            assertThat(row.toolName()).isEqualTo(KnowledgeTools.SEARCH);
            assertThat(row.strategy()).isEqualTo("hybrid");
            assertThat(row.query()).isEqualTo("retry");
            assertThat(row.triggerMessageId()).isEqualTo(question);
            assertThat(row.toolMessageId()).isEqualTo(toolMessage);
            assertThat(row.kbIds()).containsExactly(docs);
            assertThat(row.recordIds()).isNull();
            assertThat(row.chunks()).hasSize(10)
                    .allSatisfy(chunk -> assertThat(chunk.kbId()).isEqualTo(docs))
                    .allSatisfy(chunk -> assertThat(chunk.provenance()).isNotNull());
        });
        assertThat(failures()).containsExactly((String) null);
    }

    // Scenarios: Reading a document (logged); A long document (TRUNCATED); Listing documents (not logged)
    @Test
    void readsAreLoggedACutDocumentIsTruncatedAndAListIsNotLogged() {
        model.thenCall("",
                        call("c1", KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}"),
                        call("c2", KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + manual + "\"}"),
                        call("c3", KnowledgeTools.DOCUMENTS, "{}"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        List<UUID> toolMessages = toolMessageIds();
        assertThat(failures()).containsExactly(null, "TRUNCATED", null);
        List<RetrievalLogEntry> rows = retrievalLog.listBySession(session);
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).satisfies(row -> {
            assertThat(row.toolName()).isEqualTo(KnowledgeTools.DOCUMENT);
            assertThat(row.strategy()).isNull();
            assertThat(row.query()).isEqualTo("{\"documentId\":\"" + guide + "\"}");
            assertThat(row.toolMessageId()).isEqualTo(toolMessages.get(0));
            assertThat(row.chunks()).extracting(RetrievedChunk::title).containsExactly("Step 1", "Step 2", "Step 3");
            assertThat(row.chunks()).extracting(RetrievedChunk::provenance).containsOnlyNulls();
        });
        assertThat(rows.get(1)).satisfies(row -> {
            assertThat(row.toolMessageId()).isEqualTo(toolMessages.get(1));
            assertThat(row.chunks()).hasSize(30);
        });
    }

    // Scenario: A failed search (not logged)
    @Test
    void aCallThatFailedIsNotLogged() {
        model.thenCall("",
                        call("c1", KnowledgeTools.SEARCH, "{\"query\": \"retry\", \"knowledgeBaseIds\": [\"" + other + "\"]}"),
                        call("c2", KnowledgeTools.NEIGHBOURS, "{\"sectionId\": \"" + UUID.randomUUID() + "\"}"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(failures()).containsExactly("INVALID_ARGUMENTS", "INVALID_ARGUMENTS");
        assertThat(retrievalLog.listBySession(session)).isEmpty();
    }

    @Test
    void aRunWithoutKnowledgeBasesIsOfferedNoKnowledgeTool() {
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = '[]'::jsonb WHERE id = ?", agent);
        model.thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(offeredTools()).doesNotContain(KnowledgeTools.SEARCH, KnowledgeTools.DOCUMENTS);
    }

    private List<String> offeredTools() {
        return ((ToolCallingChatOptions) model.prompts.get(0).getOptions()).getToolCallbacks().stream()
                .map(tool -> tool.getToolDefinition().name()).toList();
    }

    private List<UUID> toolMessageIds() {
        return jdbcTemplate.queryForList("SELECT id FROM chat_message WHERE session_id = ? AND role = 'tool' "
                + "ORDER BY created_at", UUID.class, session);
    }

    private List<String> failures() {
        return jdbcTemplate.queryForList("SELECT metadata->'toolResponse'->>'failure' FROM chat_message WHERE session_id = ? AND role = 'tool' "
                + "ORDER BY created_at", String.class, session);
    }

    private static AssistantMessage.ToolCall call(String id, String name, String arguments) {
        return new AssistantMessage.ToolCall(id, "function", name, arguments);
    }

    private UUID ask() {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', 'How do retries work?') RETURNING id", UUID.class, session);
    }

    private void section(UUID kb, UUID doc, int number, String title, String content) {
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content).sectionNo(number)
                .embedding(unitVector(0.01f * number)).build());
    }

    /** A mode only these tests have: no fixed retrieval, the knowledge tools when the run has knowledge bases. */
    @TestConfiguration
    static class Modes {

        @Bean
        RagMode testKnowledgeMode(KnowledgeTools knowledgeTools) {
            return new RagMode() {
                @Override
                public String name() {
                    return MODE;
                }

                @Override
                public String label() {
                    return "Test knowledge";
                }

                @Override
                public String description() {
                    return "Offers the knowledge tools.";
                }

                @Override
                public int order() {
                    return 90;
                }

                @Override
                public Set<String> strategies() {
                    return Set.of("hybrid");
                }

                @Override
                public Optional<RetrievalPlan> plan(RagContext context) {
                    return Optional.empty();
                }

                @Override
                public List<ToolCallback> retrievalTools(RagContext context) {
                    return context.hasKnowledgeBases() ? knowledgeTools.callbacks() : List.of();
                }

                @Override
                public String guidance(RagContext context) {
                    return "";
                }
            };
        }

    }

}
