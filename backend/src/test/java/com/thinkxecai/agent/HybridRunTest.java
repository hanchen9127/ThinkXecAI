package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.retrieval.DocumentMetadata;
import com.thinkxecai.rag.retrieval.Provenance;
import com.thinkxecai.rag.retrieval.Reranker;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.service.RetrievalLogService;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A Hybrid run end to end below the HTTP layer (rag-modes spec, ADR 087): the real runtime, mode, strategy and both
 * searches on the database; a scripted model, a mocked embedding model, and a re-ranker that turns its candidates
 * around. What every fixed retrieval does in a run is in {@link NaiveRunTest}.
 */
@TestPropertySource(properties = {"thinkxecai.rag.hybrid.k=" + HybridRunTest.K,
        "thinkxecai.rag.hybrid.rerank-candidates=20"})
class HybridRunTest extends ServiceTestSupport {

    /** Not the default, which Naive shares, and fewer than the sections stored: a run reading another would fail. */
    static final int K = 2;
    private static final String MODEL = "deepseek-flash";
    private static final String QUESTION = "What does ERR_4012 mean?";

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

    @BeforeEach
    void aHybridAgent() {
        when(chatClientRegistry.get(MODEL)).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming(MODEL)).thenReturn(ChatClient.builder(model).build());
        when(embeddingModel.embed(anyString())).thenReturn(unitVector(0f));
        when(reranker.rerank(anyString(), any(), anyInt())).thenAnswer(call ->
                lastFirst(call.getArgument(1), call.getArgument(2)));
        agent = insertAgent("Helper");
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'HYBRID' WHERE id = ?", agent);
        session = insertChatSession(agent, "chat");
    }

    // Scenarios: One hybrid retrieval before the first model call; The retrieval log names the strategy and every
    // stage; A section with metadata (which the model is not given)
    @Test
    void itRetrievesOnceBeforeTheFirstModelCallAndLogsEveryStage() {
        UUID kb = knowledgeBaseWithThreeSections();
        model.thenReply("The card was declined.");

        UUID question = ask();
        runner.run(agent, session, question, () -> false);

        verify(embeddingModel, times(1)).embed(QUESTION);
        verify(reranker, times(1)).rerank(eq(QUESTION), any(), eq(3));
        assertThat(model.prompts).hasSize(1);
        List<Message> sent = model.prompts.get(0).getInstructions();
        assertThat(sent.get(sent.size() - 1).getText()).isEqualTo(QUESTION + """


                Retrieved context:

                [1] Error codes
                (from: guide.md, knowledge base: Docs)
                ERR_4012

                [2] Middle
                (from: guide.md, knowledge base: Docs)
                Nothing shared.""");
        assertThat(sent.get(0).getText()).endsWith("say so when they do not contain the answer.");
        assertThat(((ToolCallingChatOptions) model.prompts.get(0).getOptions()).getToolCallbacks())
                .extracting(tool -> tool.getToolDefinition().name()).doesNotContain("KnowledgeTool");
        assertThat(lastContent()).isEqualTo("The card was declined.");

        assertThat(retrievalLog.listBySession(session)).singleElement().satisfies(row -> {
            assertThat(row.mode()).isEqualTo("HYBRID");
            assertThat(row.strategy()).isEqualTo("hybrid");
            assertThat(row.triggerMessageId()).isEqualTo(question);
            assertThat(row.kbIds()).containsExactly(kb);
            assertThat(row.chunks()).extracting(RetrievedChunk::rank).containsExactly(1, 2);
            assertThat(row.chunks()).extracting(RetrievedChunk::provenance).containsExactly(
                    new Provenance(3, 1, 1.0 / 63 + 1.0 / 61, 0.7),
                    new Provenance(2, null, 1.0 / 62, 0.9));
            assertThat(row.chunks()).extracting(RetrievedChunk::metadata).containsOnly(
                    new DocumentMetadata("error_reference", null, null, List.of(), List.of("ERR_4012")));
        });
        // The heading path is for the re-ranker only.
        assertThat(countRows("retrieval_log", "session_id = ? AND chunks::text LIKE '%headingPath%'", session)).isZero();
    }

    // Scenario: A Hybrid agent without knowledge bases
    @Test
    void anAgentWithoutKnowledgeBasesSearchesNothing() {
        model.thenReply("Hi");

        runner.run(agent, session, ask(), () -> false);

        verify(embeddingModel, never()).embed(anyString());
        verify(reranker, never()).rerank(anyString(), any(), anyInt());
        List<Message> sent = model.prompts.get(0).getInstructions();
        assertThat(sent.get(sent.size() - 1).getText()).isEqualTo(QUESTION);
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    // Scenario: The re-ranker is stopped
    @Test
    void aStoppedRerankerEndsTheRunWithTheNoticeAndNoFallback() {
        knowledgeBaseWithThreeSections();
        doThrow(new IllegalStateException("Connection refused")).when(reranker).rerank(anyString(), any(), anyInt());

        runner.run(agent, session, ask(), () -> false);

        assertThat(model.prompts).isEmpty();
        assertThat(lastContent())
                .isEqualTo("The agent could not finish this request: knowledge search is not available.");
        assertThat(countRows("retrieval_log", "session_id = ?", session)).isZero();
    }

    /** Two sections near the question and a far one holding its code, so dense and keyword search disagree. */
    private UUID knowledgeBaseWithThreeSections() {
        UUID kb = insertKnowledgeBase("Docs");
        UUID doc = insertDocument(kb, "guide.md");
        jdbcTemplate.update("UPDATE document SET source_metadata = ?::jsonb WHERE id = ?",
                "{\"doc_type\": \"error_reference\", \"error_codes\": [\"ERR_4012\"]}", doc);
        section(kb, doc, "Nearest", "Nothing shared.", 0.1f);
        section(kb, doc, "Middle", "Nothing shared.", 0.2f);
        section(kb, doc, "Error codes", "ERR_4012", 0.3f);
        recordTestIdentity(kb);
        jdbcTemplate.update("UPDATE agent SET allowed_kbs = ?::jsonb WHERE id = ?", "[\"" + kb + "\"]", agent);
        return kb;
    }

    private void section(UUID kb, UUID doc, String title, String content, float away) {
        chunkMapper.insert(ChunkEntity.builder().kbId(kb).docId(doc).title(title).content(content)
                .embedding(unitVector(away)).build());
    }

    private UUID ask() {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content) "
                + "VALUES (?, 'user', ?) RETURNING id", UUID.class, session, QUESTION);
    }

    private String lastContent() {
        return jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE session_id = ? "
                + "ORDER BY created_at DESC LIMIT 1", String.class, session);
    }

    /** Ranked from 1 with scores 0.9, 0.8, ..., as the real re-ranker returns them. */
    private static List<RetrievedChunk> lastFirst(List<RetrievedChunk> candidates, int limit) {
        List<RetrievedChunk> result = new ArrayList<>();
        for (RetrievedChunk section : candidates.reversed().stream().limit(limit).toList()) {
            Provenance found = section.provenance();
            result.add(new RetrievedChunk(section.chunkId(), section.documentId(), section.kbId(), section.title(),
                    section.headingPath(), section.content(), section.documentName(), section.kbName(),
                    result.size() + 1, new Provenance(found.denseRank(), found.keywordRank(), found.fusedScore(),
                            (9 - result.size()) / 10.0), section.metadata()));
        }
        return result;
    }

}
