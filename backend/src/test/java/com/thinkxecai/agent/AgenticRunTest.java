package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.datatool.TestPacks;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.mode.AgenticRag;
import com.thinkxecai.rag.retrieval.Reranker;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import com.thinkxecai.service.RetrievalLogService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Agentic runs end to end below the HTTP layer (rag-modes and agent-runtime specs): the real mode, knowledge tools
 * and runtime with the default limits; a scripted model, a mocked embedding model, a re-ranker that keeps the fused
 * order, and the test-only pack for a record lookup.
 */
@Import(TestPacks.class)
class AgenticRunTest extends ServiceTestSupport {

    private static final String QUESTION = "Why was the retry late?";

    @Autowired
    private AgentRunner runner;

    @Autowired
    private ChunkMapper chunkMapper;

    @Autowired
    private RetrievalLogService retrievalLog;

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
    private UUID kb;
    private UUID guide;

    @BeforeEach
    void anAgenticAgentWithAKnowledgeBaseAndAPack() {
        when(chatClientRegistry.get("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(embeddingModel.embed(anyString())).thenReturn(unitVector(0f));
        when(reranker.rerank(anyString(), any(), anyInt())).thenAnswer(invocation ->
                invocation.<List<RetrievedChunk>>getArgument(1).stream().limit(invocation.<Integer>getArgument(2))
                        .toList());
        kb = insertKnowledgeBase("Docs");
        guide = insertDocument(kb, "retry-guide.md");
        jdbcTemplate.update("UPDATE document SET source_metadata = '{\"doc_type\": \"runbook\"}'::jsonb WHERE id = ?",
                guide);
        for (int i = 1; i <= 3; i++) {
            chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(guide).title("Step " + i)
                    .content("Retry schedule step " + i + ".").sectionNo(i).embedding(unitVector(0.01f * i)).build());
        }
        recordTestIdentity(kb);
        agent = insertAgent("Investigator");
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'AGENTIC', allowed_kbs = ?::jsonb, "
                + "allowed_tool_packs = ?::jsonb WHERE id = ?", "[\"" + kb + "\"]", "[\"" + TestPacks.PACK + "\"]",
                agent);
        session = insertChatSession(agent, "chat");
    }

    // Scenarios: A run with knowledge bases; An agent with the payment platform pack (the test pack here); The search
    // guidance is in the system message
    @Test
    void itMakesNoFixedRetrievalAndOffersTheKnowledgeToolsThePackAndTheGuidance() {
        model.thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        Prompt first = model.prompts.get(0);
        List<Message> sent = first.getInstructions();
        assertThat(sent.get(sent.size() - 1).getText()).isEqualTo(QUESTION);
        assertThat(offeredTools(first)).contains(KnowledgeTools.SEARCH, KnowledgeTools.NEIGHBOURS,
                KnowledgeTools.DOCUMENT, KnowledgeTools.DOCUMENTS, TestPacks.TOOL);
        String system = systemText(first);
        assertThat(system).contains(kb.toString() + ": Docs\n" + AgenticRag.SEARCH_GUIDANCE)
                .endsWith(AgenticRag.EVIDENCE_GUIDANCE)
                .contains("Only what a tool returned is verified fact.", "Never guess an id.")
                .doesNotContain(RunBudget.ANSWER_NOW);
        verify(embeddingModel, times(0)).embed(anyString());
        assertThat(retrievalLog.listBySession(session)).isEmpty();
    }

    // Scenarios: A run without knowledge bases; The rules are in the system message
    @Test
    void withoutKnowledgeBasesItGetsNoKnowledgeToolButTheRulesOfEvidence() {
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = '[]'::jsonb WHERE id = ?", agent);
        model.thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(offeredTools(model.prompts.get(0))).doesNotContain(KnowledgeTools.SEARCH, KnowledgeTools.DOCUMENTS)
                .contains(TestPacks.TOOL);
        assertThat(systemText(model.prompts.get(0))).endsWith("You have no knowledge bases.\n\n"
                + AgenticRag.EVIDENCE_GUIDANCE).doesNotContain(AgenticRag.SEARCH_GUIDANCE);
    }

    // Scenarios: The same search twice; A different argument runs
    @Test
    void aRepeatedCallIsRefusedWithoutRunningAndADifferentOneRuns() {
        model.thenCall("", call("c1", KnowledgeTools.SEARCH, "{\"query\": \"retry schedule\"}"))
                .thenCall("", call("c2", KnowledgeTools.SEARCH, "{\"docTypes\": null, \"query\": \" retry schedule \"}"))
                .thenCall("", call("c3", KnowledgeTools.SEARCH,
                        "{\"query\": \"retry schedule\", \"docTypes\": [\"runbook\"]}"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        List<Map<String, Object>> tools = toolMessages();
        assertThat(tools).extracting(tool -> tool.get("failure")).containsExactly(null, "REFUSED", null);
        assertThat((String) tools.get(1).get("content")).contains(RunBudget.REPEATED);
        verify(embeddingModel, times(2)).embed(anyString());
        assertThat(retrievalLog.listBySession(session)).hasSize(2);
    }

    // Scenarios: A second search finds the same section; The next run starts afresh
    @Test
    void aRunRefersToItsOwnEarlierSectionsAndTheNextRunGetsThemWhole() {
        String search = "{\"query\": \"retry schedule\"}";
        model.thenCall("", call("c1", KnowledgeTools.SEARCH, search))
                .thenCall("", call("c2", KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}"))
                .thenReply("Answer")
                .thenCall("", call("c3", KnowledgeTools.SEARCH, search))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);
        runner.run(agent, session, ask(), () -> false);

        assertThat(toolMessages()).extracting(tool -> ((String) tool.get("content")).contains("alreadyReturned"))
                .containsExactly(false, true, false);
        assertThat(retrievalLog.listBySession(session)).hasSize(3)
                .allSatisfy(row -> assertThat(row.chunks()).hasSize(3));
    }

    // Scenario: A call that broke is made again
    @Test
    void aSearchThatBrokeIsMadeAgainWithTheSameArguments() {
        when(embeddingModel.embed(anyString())).thenThrow(new IllegalStateException("no answer"))
                .thenReturn(unitVector(0f));
        model.thenCall("", call("c1", KnowledgeTools.SEARCH, "{\"query\": \"retry schedule\"}"))
                .thenCall("", call("c2", KnowledgeTools.SEARCH, "{\"query\": \"retry schedule\"}"))
                .thenCall("", call("c3", KnowledgeTools.SEARCH, "{\"query\": \"retry schedule\"}"))
                .thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(toolMessages()).extracting(tool -> tool.get("failure"))
                .containsExactly("TOOL_ERROR", null, "REFUSED");
        verify(embeddingModel, times(2)).embed(anyString());
    }

    // Scenario: An Agentic agent answers a question that needs documents and records (roadmap step 13)
    @Test
    void itSearchesReadsLooksUpARecordAndAnswersWithEveryCallInTheLog() {
        model.thenCall("", call("c1", KnowledgeTools.SEARCH, "{\"query\": \"retry schedule\"}"))
                .thenCall("", call("c2", KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + guide + "\"}"),
                        call("c3", TestPacks.TOOL, "{\"recordId\": \"r1\", \"environment\": \"sandbox\"}"))
                .thenReply("The retry waited for step 3. Records: r1. Unconfirmed: none.");
        UUID question = ask();

        runner.run(agent, session, question, () -> false);

        assertThat(model.prompts).hasSize(3);
        assertThat(toolMessages()).extracting(tool -> tool.get("failure")).containsExactly(null, null, null);
        assertThat(retrievalLog.listBySession(session)).extracting(RetrievalLogEntry::kind, RetrievalLogEntry::toolName)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(RetrievalLogEntry.Kind.KNOWLEDGE_TOOL, KnowledgeTools.SEARCH),
                        org.assertj.core.groups.Tuple.tuple(RetrievalLogEntry.Kind.KNOWLEDGE_TOOL, KnowledgeTools.DOCUMENT),
                        org.assertj.core.groups.Tuple.tuple(RetrievalLogEntry.Kind.DATA_TOOL, TestPacks.TOOL));
        assertThat(retrievalLog.listBySession(session)).allSatisfy(row -> {
            assertThat(row.mode()).isEqualTo(AgenticRag.NAME);
            assertThat(row.triggerMessageId()).isEqualTo(question);
        });
        assertThat(lastContent()).startsWith("The retry waited for step 3.");
    }

    // Scenario: A knowledge tool in Hybrid is unknown
    @Test
    void aKnowledgeToolCalledInHybridIsUnknown() {
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'HYBRID' WHERE id = ?", agent);
        model.thenCall("", call("c1", KnowledgeTools.SEARCH, "{\"query\": \"retry\"}")).thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(toolMessages()).extracting(tool -> tool.get("failure")).containsExactly("UNKNOWN_TOOL");
        assertThat(retrievalLog.listBySession(session)).extracting(RetrievalLogEntry::kind)
                .containsExactly(RetrievalLogEntry.Kind.RETRIEVAL);
    }

    // Scenario: A Hybrid run is not limited
    @Test
    void aHybridRunIsLimitedOnlyByTheStepCap() {
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'HYBRID' WHERE id = ?", agent);
        for (int i = 0; i < 15; i++) {
            model.thenCall("", call("c" + i, "getDate", "{}"));
        }
        model.thenReply("Answer");

        runner.run(agent, session, ask(), () -> false);

        assertThat(model.prompts).hasSize(16);
        assertThat(toolMessages()).hasSize(15).extracting(tool -> tool.get("failure")).containsOnlyNulls();
        assertThat(lastContent()).isEqualTo("Answer");
    }

    private static List<String> offeredTools(Prompt prompt) {
        return ((ToolCallingChatOptions) prompt.getOptions()).getToolCallbacks().stream()
                .map(tool -> tool.getToolDefinition().name()).toList();
    }

    private static String systemText(Prompt prompt) {
        return prompt.getInstructions().stream().filter(SystemMessage.class::isInstance).findFirst()
                .orElseThrow().getText();
    }

    private UUID ask() {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, QUESTION);
    }

    private List<Map<String, Object>> toolMessages() {
        return jdbcTemplate.queryForList("SELECT content, metadata->'toolResponse'->>'failure' AS failure "
                + "FROM chat_message WHERE session_id = ? AND role = 'tool' ORDER BY created_at", session);
    }

    private String lastContent() {
        return jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE session_id = ? "
                + "ORDER BY created_at DESC LIMIT 1", String.class, session);
    }

}
