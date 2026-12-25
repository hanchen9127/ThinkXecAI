package com.thinkxecai.agent;

import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.datatool.TestPacks;
import com.thinkxecai.evaluation.EvalRunner;
import com.thinkxecai.evaluation.conversation.UserKeywords;
import com.thinkxecai.mapper.ChunkMapper;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.model.entity.ChunkEntity;
import com.thinkxecai.rag.retrieval.Reranker;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import com.thinkxecai.service.ServiceTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.thinkxecai.agent.ScriptedChatModel.call;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Agentic evaluation runs through the real runtime (evaluation spec, ADR 097): a scripted model, a pack that exists only
 * in tests, and one document of three sections, read whole with the document tool. The runner is called directly, in the
 * test's transaction; starting a run is EvalRunServiceTest's.
 */
@Import(TestPacks.class)
@TestPropertySource(properties = {"thinkxecai.rag.agentic.max-model-calls=3", "thinkxecai.run-clock.zone=UTC"})
class AgenticEvaluationTest extends ServiceTestSupport {

    private static final BooleanSupplier NO_STOP = () -> false;
    /** The project's own keywords, made up for these cases. */
    private static final UserKeywords KEYWORDS = new UserKeywords(Map.of(
            "environment", List.of("environment"), "account", List.of("account")), "Nothing more to add.");

    @Autowired
    private EvalRunner runner;

    @Autowired
    private EvalCaseMapper caseMapper;

    @Autowired
    private ChunkMapper chunkMapper;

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
    private UUID kb;
    private UUID document;
    private UUID first;
    private UUID third;
    private UUID dataset;
    private UUID run;

    @BeforeEach
    void aRunOfAnAgenticAgent() {
        when(chatClientRegistry.get("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(chatClientRegistry.getForStreaming("deepseek-flash")).thenReturn(ChatClient.builder(model).build());
        when(embeddingModel.embed(anyString())).thenReturn(unitVector(0f));
        when(reranker.rerank(anyString(), any(), anyInt())).thenAnswer(call ->
                ((List<RetrievedChunk>) call.getArgument(1)).stream().limit(call.<Integer>getArgument(2)).toList());
        jdbcTemplate.update("DELETE FROM eval_run");
        kb = insertKnowledgeBase("Docs");
        document = insertDocument(kb, "guide.md");
        first = section(1);
        section(2);
        third = section(3);
        recordTestIdentity(kb);
        agent = insertAgent("Support");
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'AGENTIC', allowed_tool_packs = ?::jsonb, allowed_kbs = ?::jsonb "
                + "WHERE id = ?", "[\"" + TestPacks.PACK + "\"]", "[\"" + kb + "\"]", agent);
        dataset = jdbcTemplate.queryForObject(
                "INSERT INTO eval_dataset (name, source) VALUES ('agentic', 'MANUAL') RETURNING id", UUID.class);
        run = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status, cases_total)
                VALUES (?, 'AGENT', ?, '{}', '["agentic"]', '[3, 5, 10]', '{}', 'RUNNING', 3) RETURNING id""",
                UUID.class, dataset, agent);
    }

    // Scenarios: The run clock is the case's moment; Usage is read from the replies; Records by hand (stored)
    @Test
    void aCaseIsAskedOnceAtItsOwnMomentAndItsSessionIsScored() {
        insertCase("Q-1", "2026-01-15T10:00:00Z", evidence(List.of(first, third), "sql:test:r1", "sql:test:r2"));
        model.then(() -> ScriptedChatModel.withUsage(ScriptedChatModel.calls("", lookup("c1", "r1"), read("c2")), 1200, 100))
                .then(() -> ScriptedChatModel.withUsage(ScriptedChatModel.reply("Answer"), 1900, 200));

        execute(NO_STOP);

        assertThat(runRow()).containsEntry("status", "COMPLETED").containsEntry("cases_done", 1);
        // Scenario: An evaluation run does not stream (ADR 103): plain calls, no text event
        verify(chatClientRegistry, never()).getForStreaming(anyString());
        verify(publisher, never()).publishText(any(), any());
        Map<String, Object> row = caseRow("Q-1");
        UUID session = (UUID) row.get("session_id");
        assertThat(row).containsEntry("outcome", "ANSWERED").containsEntry("reason", null)
                .containsEntry("model_calls", 2).containsEntry("tool_calls", 2)
                .containsEntry("max_prompt_tokens", 1900).containsEntry("total_tokens", 3400)
                .containsEntry("returned", "[\"sql:test:r1\"]")
                .containsEntry("relevant", "[\"sql:test:r1\", \"sql:test:r2\"]")
                .containsEntry("record_metrics", "{\"recall\": 0.5, \"precision\": 1.0}");
        assertThat(jdbcTemplate.queryForMap("SELECT title, agent_id, eval_run_id FROM chat_session WHERE id = ?", session))
                .containsEntry("title", "Q-1").containsEntry("agent_id", agent).containsEntry("eval_run_id", run);
        List<Map<String, Object>> messages = messages(session);
        assertThat(messages).extracting(message -> message.get("role"))
                .containsExactly("user", "assistant", "tool", "tool", "assistant");
        assertThat(messages.get(0)).containsEntry("content", "Question Q-1");
        assertThat((String) messages.get(2).get("content")).contains("2026-01-15T10:00:00Z");
        // Scenario: An evaluation case's run
        assertThat(countRows("chat_run", "session_id = ?", session)).isZero();
        assertThat(row).containsEntry("tool_result_chars",
                ((String) messages.get(2).get("content")).length() + ((String) messages.get(3).get("content")).length());
        assertThat(model.prompts.get(0).getInstructions().get(0).getText()).contains("2026-01-15");
        // The document's three sections in order, two of them the case's evidence.
        assertThat(row.get("section_metrics").toString()).startsWith("{\"recall\": 1.0, \"precision\": 0.66");
        Map<String, Object> result = jdbcTemplate.queryForMap("SELECT strategy, retrieved->>0 AS top, "
                + "jsonb_array_length(retrieved) AS sections, metrics->'3'->>'recall' AS at3, metrics->'3'->>'mrr' AS mrr, "
                + "(SELECT string_agg(k, ',' ORDER BY k::int) FROM jsonb_object_keys(metrics) k) AS ks "
                + "FROM eval_result WHERE run_id = ?", run);
        assertThat(result).containsEntry("strategy", "agentic").containsEntry("top", first.toString())
                .containsEntry("sections", 3).containsEntry("at3", "1.0").containsEntry("mrr", "1.0")
                .containsEntry("ks", "3,5,10");
    }

    // Scenario: Evaluation runs save replies as before (ADR 106)
    @Test
    void anEvaluationKeepsAReplyThatWritesToolCallsAsText() {
        insertCase("Q-1", null, evidence(List.of(first)));
        model.thenReply("<｜｜DSML｜｜ invoke");

        execute(NO_STOP);

        assertThat(runRow()).containsEntry("status", "COMPLETED").containsEntry("cases_done", 1);
        assertThat(model.prompts).hasSize(1);
    }

    // Scenarios: Each case in a session of its own; The run clock is the case's moment (ADR 100)
    @Test
    void eachCaseIsAskedOnceInASessionOfItsOwnAtTheCasesMoment() {
        insertCase("Q-1", "2026-01-15T10:00:00Z", evidence(List.of(first)));
        insertCase("Q-2", null, evidence(List.of(first)));
        model.thenCall("", lookup("c1", "r1")).thenReply("Answer one").thenReply("Two");
        jdbcTemplate.update("UPDATE eval_run SET cases_total = 2 WHERE id = ?", run);

        execute(NO_STOP);

        assertThat(runRow()).containsEntry("status", "COMPLETED").containsEntry("cases_done", 2);
        assertThat(countRows("chat_session", "eval_run_id = ?", run)).isEqualTo(2);
        assertThat(countRows("eval_result", "run_id = ?", run)).isEqualTo(2);
        List<Map<String, Object>> messages = messages((UUID) caseRow("Q-1").get("session_id"));
        assertThat(instantIn((String) messages.get(2).get("content"))).isEqualTo(Instant.parse("2026-01-15T10:00:00Z"));
        assertThat(messages.get(3)).containsEntry("content", "Answer one");
        assertThat(caseRow("Q-2")).containsEntry("outcome", "ANSWERED");
    }

    // Scenario: A Hybrid case (its first reply is the answer; its ranking is its retrieval) (ADR 100)
    @Test
    void aHybridCaseIsItsFirstReplyAndItsRankingIsWhatItsRetrievalReturned() {
        jdbcTemplate.update("UPDATE agent SET rag_mode = 'HYBRID', allowed_tool_packs = '[]'::jsonb WHERE id = ?", agent);
        // A case that holds facts back: a fixed pipeline's first reply is still its answer, with no turn played.
        insertHeldBackCase("Q-1", 2);
        jdbcTemplate.update("UPDATE eval_case SET expected_evidence = ?::jsonb WHERE dataset_id = ?",
                evidence(List.of(first, third)), dataset);
        model.thenReply("Hybrid's answer?");

        execute("hybrid", NO_STOP);

        Map<String, Object> row = caseRow("Q-1");
        assertThat(row).containsEntry("outcome", "ANSWERED").containsEntry("model_calls", 1)
                .containsEntry("tool_calls", 0).containsEntry("reason", null).containsEntry("turns", 0);
        UUID session = (UUID) row.get("session_id");
        List<String> logged = jdbcTemplate.queryForList("""
                SELECT c->>'chunkId' FROM retrieval_log l, jsonb_array_elements(l.chunks) WITH ORDINALITY AS e(c, n)
                WHERE l.session_id = ? AND l.kind = 'RETRIEVAL' ORDER BY n""", String.class, session);
        assertThat(logged).hasSize(3);
        assertThat(jdbcTemplate.queryForList("""
                SELECT e.id FROM eval_result r, jsonb_array_elements_text(r.retrieved) WITH ORDINALITY AS e(id, n)
                WHERE r.run_id = ? AND r.strategy = 'hybrid' ORDER BY n""", String.class, run))
                .isEqualTo(logged);
        assertThat(row.get("section_metrics").toString()).startsWith("{\"recall\": 1.0, \"precision\": 0.66");
    }

    // Scenario: A question answered and then an answer
    @Test
    void theSimulatedUsersReplyIsPostedAndTheAgentRunsAgainUntilItAnswers() {
        insertHeldBackCase("Q-1", 2);
        model.thenCall("", ask("c1", "Which environment is it?")).thenReply("The answer");

        execute(NO_STOP);

        Map<String, Object> row = caseRow("Q-1");
        assertThat(row).containsEntry("outcome", "ANSWERED").containsEntry("turns", 1).containsEntry("model_calls", 2);
        List<Map<String, Object>> messages = messages((UUID) row.get("session_id"));
        assertThat(messages).extracting(message -> message.get("role"))
                .containsExactly("user", "assistant", "tool", "assistant", "user", "assistant");
        assertThat(messages).extracting(message -> message.get("content"))
                .containsSubsequence("Question Q-1", "Which environment is it?", "in the sandbox", "The answer");
        // The reply goes the normal path: its case conditions are read from it as a chat's message's are.
        assertThat(model.extractions).hasSize(2);
        assertThat(model.extractions.get(1).getContents()).contains("in the sandbox");
        assertThat(model.extractions.get(0).getContents()).doesNotContain("in the sandbox");
    }

    // Scenarios: A later turn keeps the question; The run clock is the case's moment
    @Test
    void aLaterTurnSeesTheCasesQuestionWhateverTheAgentsMessageLength() {
        jdbcTemplate.update("UPDATE agent SET chat_options = jsonb_set(chat_options, '{messageLength}', '2') WHERE id = ?",
                agent);
        insertHeldBackCase("Q-1", 2);
        jdbcTemplate.update("UPDATE eval_case SET as_of = '2026-01-15T10:00:00Z' WHERE dataset_id = ?", dataset);
        model.thenCall("", ask("c1", "Which environment is it?")).thenReply("The answer");

        execute(NO_STOP);

        assertThat(caseRow("Q-1")).containsEntry("outcome", "ANSWERED").containsEntry("turns", 1);
        assertThat(model.prompts).hasSize(2);
        assertThat(model.prompts.get(1).getInstructions()).extracting(message -> message.getText())
                .containsSubsequence("Question Q-1", "Which environment is it?", "in the sandbox");
        // The second turn runs at the case's moment too, not at the run's start.
        assertThat(model.prompts.get(1).getInstructions().get(0).getText()).contains("2026-01-15");
    }

    // Scenario: A limit of two
    @Test
    void anAgentThatAsksOnceMoreThanTheCaseAllowsEndsItWithoutAnAnswer() {
        insertHeldBackCase("Q-1", 2);
        model.thenCall("", ask("c1", "Which environment?")).thenCall("", ask("c2", "Which account?"))
                .thenCall("", ask("c3", "Anything else?"));

        execute(NO_STOP);

        Map<String, Object> row = caseRow("Q-1");
        assertThat(row).containsEntry("outcome", "ASKED_USER").containsEntry("turns", 2).containsEntry("model_calls", 3);
        assertThat(messages((UUID) row.get("session_id"))).filteredOn(message -> "user".equals(message.get("role")))
                .extracting(message -> message.get("content"))
                .containsExactly("Question Q-1", "in the sandbox", "account acct_9");
        assertThat(model.prompts).hasSize(3);
    }

    // Scenario: Two turns summed
    @Test
    void aCasesCountsAreSummedOverItsTurns() {
        insertHeldBackCase("Q-1", 1);
        model.thenCall("", lookup("c1", "r1"), lookup("c2", "r2")).thenCall("", ask("c3", "Which environment?"))
                .thenCall("", lookup("c4", "r3"), ask("c5", "Which account?"));

        execute(NO_STOP);

        assertThat(caseRow("Q-1")).containsEntry("turns", 1).containsEntry("model_calls", 3)
                .containsEntry("tool_calls", 5).containsEntry("outcome", "ASKED_USER");
    }

    @Test
    void aStopBetweenTurnsKeepsNothingOfTheCase() {
        insertHeldBackCase("Q-1", 2);
        model.thenCall("", ask("c1", "Which environment?"));

        // The stop comes once the question is saved, after the first turn's run.
        execute(() -> countRows("chat_message", "content = ?", "Which environment?") > 0);

        assertThat(countRows("eval_agent_case", "run_id = ?", run)).isZero();
        assertThat(countRows("chat_session", "eval_run_id = ?", run)).isZero();
        // Nothing more is posted or read once the stop is seen.
        assertThat(model.prompts).hasSize(1);
        assertThat(model.extractions).hasSize(1);
    }

    // Scenarios: A case that asks the user; A provider without usage; No knowledge tool was called
    @Test
    void aCaseThatAsksTheUserIsStoredAndNobodyAnswers() {
        insertCase("Q-1", null, evidence(List.of(first)));
        model.thenCall("", call("c1", AskUserTool.NAME,
                "{\"missingFields\": [\"account\"], \"question\": \"Which account?\"}"));

        execute(NO_STOP);

        Map<String, Object> row = caseRow("Q-1");
        assertThat(row).containsEntry("outcome", "ASKED_USER").containsEntry("model_calls", 1).containsEntry("turns", 0)
                .containsEntry("tool_calls", 1).containsEntry("total_tokens", null)
                .containsEntry("max_prompt_tokens", null).containsEntry("record_metrics", null)
                .containsEntry("section_metrics", "{\"recall\": 0.0, \"precision\": 0.0}");
        assertThat(messages((UUID) row.get("session_id"))).extracting(message -> message.get("role"))
                .containsExactly("user", "assistant", "tool", "assistant");
        assertThat(jdbcTemplate.queryForObject("SELECT (metrics->'10'->>'recall')::float8 FROM eval_result WHERE run_id = ?",
                Double.class, run)).isZero();
        assertThat(model.prompts).hasSize(1);
    }

    // A run that ends at its model-call limit (ADR 095): its notice is no model call
    @Test
    void aCaseThatUsesUpItsModelCallsSaysSo() {
        insertCase("Q-1", null, evidence(List.of()));
        model.thenCall("", lookup("c1", "r1")).thenCall("", lookup("c2", "r2")).thenCall("", lookup("c3", "r3"));

        execute(NO_STOP);

        assertThat(caseRow("Q-1")).containsEntry("outcome", "MODEL_CALLS").containsEntry("model_calls", 3)
                .containsEntry("reason", null).containsEntry("section_metrics", null)
                .containsEntry("returned", "[\"sql:test:r1\", \"sql:test:r2\"]").containsEntry("record_metrics", null);
        assertThat(jdbcTemplate.queryForObject("SELECT metrics IS NULL FROM eval_result WHERE run_id = ?", Boolean.class,
                run)).isTrue();
    }

    // Scenario: The model service fails for one case (the report's part: EvalReportServiceTest)
    @Test
    void aCaseWhoseModelFailsIsStoredFailedAndTheRunGoesOn() {
        String evidence = evidence(List.of(first), "sql:test:r1");
        insertCase("Q-1", null, evidence);
        insertCase("Q-2", null, evidence);
        insertCase("Q-3", null, evidence);
        model.thenReply("One")
                .thenCall("", lookup("c1", "r1"))
                .then(() -> {
                    throw new IllegalStateException("The model service is down");
                })
                .thenReply("Three");

        execute(NO_STOP);

        assertThat(runRow()).containsEntry("status", "COMPLETED").containsEntry("cases_done", 3);
        assertThat(caseRow("Q-2")).containsEntry("outcome", "FAILED").containsEntry("reason", AgentNotices.MODEL_FAILED)
                .containsEntry("model_calls", 1).containsEntry("returned", "[\"sql:test:r1\"]")
                .containsEntry("record_metrics", null).containsEntry("section_metrics", null);
        assertThat(caseRow("Q-3")).containsEntry("outcome", "ANSWERED");
        assertThat(jdbcTemplate.queryForList("SELECT c.external_id FROM eval_result r JOIN eval_case c ON c.id = r.case_id "
                + "WHERE r.run_id = ? ORDER BY 1", String.class, run)).containsExactly("Q-1", "Q-3");
    }

    // Scenario: A service is down for one case
    @Test
    void aCaseWhoseToolBrokeForGoodIsStoredFailed() {
        insertCase("Q-1", null, evidence(List.of(first)));
        insertCase("Q-2", null, evidence(List.of(first)));
        when(embeddingModel.embed(anyString())).thenThrow(new IllegalStateException("down"));
        model.thenCall("", search("c1")).thenReply("Nothing was found").thenReply("Two");

        execute(NO_STOP);

        assertThat(runRow()).containsEntry("status", "COMPLETED").containsEntry("cases_done", 2);
        assertThat(caseRow("Q-1")).containsEntry("outcome", "FAILED")
                .containsEntry("reason", "A tool broke and did not work again: knowledgeSearch.")
                .containsEntry("section_metrics", null);
        assertThat(caseRow("Q-2")).containsEntry("outcome", "ANSWERED");
        assertThat(countRows("eval_result", "run_id = ?", run)).isEqualTo(1);
    }

    // Scenario: A tool breaks and works again
    @Test
    void aCaseWhoseToolWorkedAgainIsMeasured() {
        insertCase("Q-1", null, evidence(List.of(first)));
        when(embeddingModel.embed(anyString())).thenThrow(new IllegalStateException("down")).thenReturn(unitVector(0f));
        model.thenCall("", search("c1")).thenCall("", call("c2", KnowledgeTools.SEARCH, "{\"query\": \"step\"}"))
                .thenReply("Found");

        execute(NO_STOP);

        assertThat(caseRow("Q-1")).containsEntry("outcome", "ANSWERED").containsEntry("reason", null);
        assertThat(caseRow("Q-1").get("section_metrics").toString()).startsWith("{\"recall\": 1.0");
    }

    // Scenario: A case without a moment of its own
    @Test
    void casesWithoutAMomentRunAtTheRunsStart() {
        insertCase("Q-1", null, evidence(List.of()));
        insertCase("Q-2", null, evidence(List.of()));
        model.thenCall("", lookup("c1", "r1")).thenReply("One").thenCall("", lookup("c2", "r1")).thenReply("Two");
        Instant before = Instant.now();

        execute(NO_STOP);

        List<Instant> seen = List.of("Q-1", "Q-2").stream()
                .map(id -> (String) messages((UUID) caseRow(id).get("session_id")).get(2).get("content"))
                .map(AgenticEvaluationTest::instantIn).toList();
        assertThat(seen.get(0)).isBetween(before.truncatedTo(ChronoUnit.SECONDS), Instant.now());
        assertThat(seen.get(1)).isEqualTo(seen.get(0));
    }

    // Scenario: A stop while a model call fails
    @Test
    void aModelCallThatFailsWhileAStopWaitsKeepsNothingOfTheCase() {
        insertCase("Q-1", null, evidence(List.of(first)));
        AtomicBoolean stop = new AtomicBoolean();
        model.then(() -> {
            stop.set(true);
            throw new IllegalStateException("The model service is down");
        });

        execute(stop::get);

        assertThat(runRow()).containsEntry("status", "STOPPED").containsEntry("cases_done", 0);
        assertThat(countRows("eval_agent_case", "run_id = ?", run)).isZero();
        assertThat(countRows("chat_session", "eval_run_id = ?", run)).isZero();
    }

    // Scenario: Stopping an Agentic case midway
    @Test
    void aStopEndsTheRunningCaseAndKeepsNothingOfIt() {
        insertCase("Q-1", null, evidence(List.of(first)));
        insertCase("Q-2", null, evidence(List.of(first)));
        insertCase("Q-3", null, evidence(List.of(first)));
        model.thenReply("One").thenCall("", lookup("c1", "r1")).thenReply("Never asked for");

        execute(() -> model.prompts.size() >= 2);

        assertThat(runRow()).containsEntry("status", "STOPPED").containsEntry("cases_done", 1);
        assertThat(jdbcTemplate.queryForList("SELECT title FROM chat_session WHERE eval_run_id = ?", String.class, run))
                .containsExactly("Q-1");
        assertThat(countRows("eval_agent_case", "run_id = ?", run)).isEqualTo(1);
        assertThat(countRows("eval_result", "run_id = ?", run)).isEqualTo(1);
        assertThat(model.prompts).hasSize(2);
    }

    // "A failure outside one case SHALL fail the run"
    @Test
    void anAgentDeletedDuringTheRunFailsTheRunAtTheNextCase() {
        insertCase("Q-1", null, evidence(List.of(first)));
        insertCase("Q-2", null, evidence(List.of(first)));
        model.then(() -> {
            jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);
            return ScriptedChatModel.reply("One");
        });

        execute(NO_STOP);

        assertThat(runRow()).containsEntry("status", "FAILED").containsEntry("cases_done", 1)
                .containsEntry("reason", "Case Q-2: the run's agent was deleted");
        assertThat(countRows("chat_session", "eval_run_id = ?", run)).isEqualTo(1);
    }

    private void execute(BooleanSupplier stopRequested) {
        execute("agentic", stopRequested);
    }

    private void execute(String strategy, BooleanSupplier stopRequested) {
        runner.run(new EvalRunner.Plan(run, dataset, List.of(kb), caseMapper.listForRun(dataset, null, null, null), agent,
                List.of(strategy), List.of(3, 5, 10), KEYWORDS), stopRequested);
    }

    private Map<String, Object> runRow() {
        return jdbcTemplate.queryForMap("SELECT status, reason, cases_done FROM eval_run WHERE id = ?", run);
    }

    private Map<String, Object> caseRow(String externalId) {
        return jdbcTemplate.queryForMap("""
                SELECT a.session_id, a.outcome, a.reason, a.model_calls, a.tool_calls, a.max_prompt_tokens, a.total_tokens,
                       a.tool_result_chars, a.records_returned::text AS returned, a.records_relevant::text AS relevant,
                       a.record_metrics::text AS record_metrics, a.section_metrics::text AS section_metrics, a.turns
                FROM eval_agent_case a JOIN eval_case c ON c.id = a.case_id
                WHERE a.run_id = ? AND c.external_id = ?""", run, externalId);
    }

    private List<Map<String, Object>> messages(UUID session) {
        return jdbcTemplate.queryForList("SELECT role, content FROM chat_message WHERE session_id = ? ORDER BY created_at",
                session);
    }

    private void insertCase(String externalId, String asOf, String evidence) {
        insertCase(externalId, asOf, evidence, null);
    }

    /** A case whose script holds an environment fact and an account fact back, with {@code turns} replies. */
    private void insertHeldBackCase(String externalId, int turns) {
        insertCase(externalId, null, evidence(List.of(first)), """
                {"mode": "progressive_disclosure", "max_clarification_turns": %d, "available_user_facts": [
                  {"fact_id": "f_env", "category": "environment", "user_value": "in the sandbox"},
                  {"fact_id": "f_acct", "category": "account", "user_value": "account acct_9"}]}""".formatted(turns));
    }

    private void insertCase(String externalId, String asOf, String evidence, String conversation) {
        jdbcTemplate.update("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split, as_of,
                                       expected_evidence, conversation, alignment_status, source)
                VALUES (?, ?, ?, 'MULTI_SOURCE', 1, 'DEV', ?::timestamptz, ?::jsonb, ?::jsonb, 'ALIGNED', 'MANUAL')""",
                dataset, externalId, "Question " + externalId, asOf, evidence, conversation);
    }

    private static AssistantMessage.ToolCall ask(String id, String question) {
        return call(id, AskUserTool.NAME, "{\"missingFields\": [\"environment\"], \"question\": \"" + question + "\"}");
    }

    private static String evidence(List<UUID> chunks, String... records) {
        return "{\"documents\": [" + String.join(", ", chunks.stream().map(id -> "{\"chunkId\": \"" + id + "\"}").toList())
                + "], \"records\": [" + String.join(", ", List.of(records).stream().map(id -> "\"" + id + "\"").toList())
                + "]}";
    }

    private static AssistantMessage.ToolCall lookup(String id, String recordId) {
        return call(id, TestPacks.TOOL, "{\"recordId\": \"" + recordId + "\", \"environment\": \"sandbox\"}");
    }

    private static AssistantMessage.ToolCall search(String id) {
        return call(id, KnowledgeTools.SEARCH, "{\"query\": \"text\"}");
    }

    /** The time a test pack's answer says it saw. */
    private static Instant instantIn(String content) {
        Matcher time = Pattern.compile("\\d{4}-\\d\\d-\\d\\dT[\\d:.]+Z").matcher(content);
        assertThat(time.find()).as(content).isTrue();
        return Instant.parse(time.group());
    }

    private AssistantMessage.ToolCall read(String id) {
        return call(id, KnowledgeTools.DOCUMENT, "{\"documentId\": \"" + document + "\"}");
    }

    private UUID section(int number) {
        ChunkEntity chunk = ChunkEntity.builder().kbId(kb).docId(document).title("Step " + number).content("Text " + number)
                .sectionNo(number).embedding(unitVector(0.01f * number)).build();
        chunkMapper.insert(chunk);
        return chunk.getId();
    }

}
