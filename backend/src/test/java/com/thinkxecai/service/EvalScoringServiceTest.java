package com.thinkxecai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.agent.model.ChatClientRegistry;
import com.thinkxecai.evaluation.scoring.JudgePrompts;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.RetrievalLogEntry;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalScoringVO.Status;
import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import com.thinkxecai.rag.tool.KnowledgeTools;
import com.thinkxecai.service.impl.BackgroundWork;
import com.thinkxecai.service.impl.EvalScoringFacadeServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Scoring a completed Agentic run (spec evaluation, ADR 099) from rows written here: a run of five cases, Q-1, Q-2 and
 * Q-4 answered, Q-3 ended asking the user after a first reply and Q-5 failed. Each case's session holds the question,
 * one knowledge search that returned one guide section, and the reply. The judge is a scripted model: every statement
 * holds, the answer has one relevant claim, and the claim is supported. Scorings commit on their own thread, so these tests remove what they
 * created.
 */
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class EvalScoringServiceTest extends ServiceTestSupport {

    private static final String PREFIX = "scoring-";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private EvalScoringFacadeService service;

    @Autowired
    private EvalRunFacadeService runs;

    @Autowired
    private BenchmarkImportFacadeService imports;

    @Autowired
    private BackgroundWork work;

    @Autowired
    private RetrievalLogService retrievalLog;

    @Autowired
    private EvalScoringMapper scoringMapper;

    @MockitoBean
    private ChatClientRegistry chatClientRegistry;

    /** For the retrieval run one test starts: every query is the same vector. */
    @MockitoBean
    private EmbeddingModel embeddingModel;

    private final Judge judge = new Judge();
    private UUID agent;
    private UUID guides;
    private UUID dataset;
    private UUID run;
    private final Map<String, UUID> cases = new LinkedHashMap<>();
    private final Map<String, UUID> sessions = new LinkedHashMap<>();

    /** The scripted judge: every reply is usable unless told otherwise. */
    private static final class Judge implements ChatModel {

        final List<String> judged = new CopyOnWriteArrayList<>();
        volatile String outageFor;
        volatile CountDownLatch entered = new CountDownLatch(0);
        volatile CountDownLatch release = new CountDownLatch(0);

        @Override
        public ChatResponse call(Prompt prompt) {
            String system = prompt.getInstructions().get(0).getText();
            JsonNode input = read(prompt.getInstructions().get(1).getText());
            String reply;
            if (system.startsWith(JudgePrompts.STATEMENTS)) {
                String question = input.get("question").asText();
                entered.countDown();
                await(release);
                if (question.equals(outageFor)) {
                    throw new IllegalStateException("judge service down");
                }
                judged.add(question);
                StringBuilder verdicts = new StringBuilder("{\"verdicts\": [");
                for (String list : List.of("required", "forbidden")) {
                    for (JsonNode statement : input.get(list)) {
                        verdicts.append(verdicts.length() > 14 ? ", " : "").append("{\"id\": \"")
                                .append(statement.get("id").asText()).append("\", \"verdict\": ")
                                .append(list.equals("required")).append(", \"reason\": \"as stated\"}");
                    }
                }
                reply = verdicts.append("]}").toString();
            } else if (system.startsWith(JudgePrompts.CLAIMS)) {
                reply = "{\"claims\": [{\"text\": \"The refund was declined.\", \"relevant\": true}]}";
            } else {
                reply = "{\"verdicts\": [{\"id\": \"C1\", \"supported\": true}]}";
            }
            return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(reply).build())));
        }

        private static JsonNode read(String text) {
            try {
                return JSON.readTree(text);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }

        private static void await(CountDownLatch latch) {
            try {
                latch.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

    }

    @BeforeEach
    void aCompletedAgenticRun() {
        when(chatClientRegistry.get("qwen3.8-flash")).thenReturn(ChatClient.builder(judge).build());
        when(embeddingModel.embed(anyString())).thenReturn(ANY_EMBEDDING);
        agent = insertAgent(PREFIX + "agent");
        guides = insertKnowledgeBase(PREFIX + "guides");
        UUID tickets = insertKnowledgeBase(PREFIX + "tickets");
        dataset = jdbcTemplate.queryForObject("INSERT INTO eval_dataset (name, source, release_id) "
                + "VALUES ('scoring', 'MANUAL', 'scoring-release') RETURNING id", UUID.class);
        jdbcTemplate.update("INSERT INTO eval_dataset_kb (dataset_id, corpus, kb_id, tool_name) VALUES "
                + "(?, 'guides', ?, 'search_guides'), (?, 'tickets', ?, 'search_tickets')", dataset, guides, dataset,
                tickets);
        run = insertRun("deepseek-chat", "COMPLETED");
        answered("Q-1");
        answered("Q-2");
        endedWith("Q-3", "ASKED_USER", "Which account do you mean?", null);
        answered("Q-4");
        endedWith("Q-5", "FAILED", "", "The model failed.");
    }

    @AfterEach
    void removeWhatTheTestCreated() {
        judge.release.countDown();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (countRows("eval_scoring", "status = 'RUNNING'") + countRows("eval_run", "status = 'RUNNING'") > 0
                && Instant.now().isBefore(deadline)) {
            sleep();
        }
        jdbcTemplate.update("DELETE FROM eval_dataset WHERE release_id LIKE 'scoring-%'");
        jdbcTemplate.update("DELETE FROM agent WHERE name LIKE 'scoring-%'");
        jdbcTemplate.update("DELETE FROM knowledge_base WHERE name LIKE 'scoring-%'");
    }

    // Scenarios: A run is scored without its agent; A run that asked has no answer
    @Test
    void aRunIsScoredFromWhatItStoredEvenWithoutItsAgent() {
        jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);
        int messages = countRows("chat_message", "session_id IN (SELECT id FROM chat_session WHERE eval_run_id = ?)",
                run);

        EvalScoringVO started = service.startScoring(run);

        assertThat(started.getStatus()).isEqualTo(Status.RUNNING);
        assertThat(started.getJudgeModel()).isEqualTo("qwen3.8-flash");
        assertThat(started.getPromptVersion()).isEqualTo(JudgePrompts.VERSION);
        assertThat(started.getCasesTotal()).isEqualTo(4);
        assertThat(started.getSupportCorpusSet()).isFalse();
        EvalScoringVO done = awaitFinished(started);
        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getCasesDone()).isEqualTo(4);
        assertThat(done.getJudgeCalls()).isEqualTo(9);
        assertThat(done.getJudgeTokens()).isNull();
        assertThat(scoringMapper.resume(UUID.fromString(started.getId()))).as("a completed scoring stays completed")
                .isZero();
        assertThat(judge.judged).containsExactly("Question Q-1", "Question Q-2", "Question Q-4");
        assertThat(countRows("chat_message", "session_id IN (SELECT id FROM chat_session WHERE eval_run_id = ?)", run))
                .isEqualTo(messages);

        UUID scoring = UUID.fromString(done.getId());
        assertThat(score(scoring, "Q-3")).containsEntry("answered", false).containsEntry("claims", null)
                .containsEntry("faithfulness", null).containsEntry("only_support_cases", null);
        assertThat(countRows("eval_verdict", "scoring_id = ? AND case_id = ?", scoring, cases.get("Q-3"))).isZero();
        assertThat(countRows("eval_answer_score", "scoring_id = ? AND case_id = ?", scoring, cases.get("Q-5")))
                .isZero();
        assertThat(score(scoring, "Q-1")).containsEntry("answered", true)
                .containsEntry("faithfulness", "{\"total\": 1, \"counted\": 1}")
                .containsEntry("relevancy", "{\"total\": 1, \"counted\": 1}")
                .containsEntry("tools_used", "{\"total\": 2, \"counted\": 1}")
                .containsEntry("steps", "{\"total\": 2, \"completed\": 1, \"concludes\": false}")
                .containsEntry("calls_wasted", "{\"total\": 1, \"counted\": 0}");
        assertThat(jdbcTemplate.queryForList("SELECT kind, position, judge_verdict, overlap, verdict::text AS verdict, "
                        + "reason, decided_by FROM eval_verdict WHERE scoring_id = ? AND case_id = ? "
                        + "ORDER BY kind DESC, position", scoring, cases.get("Q-1")))
                .containsExactly(
                        verdict("REQUIRED", 0, true, true, "{\"holds\": true}", "as stated", "qwen3.8-flash"),
                        verdict("REQUIRED", 1, true, true, "{\"holds\": true}", "as stated", "qwen3.8-flash"),
                        verdict("FORBIDDEN", 0, false, null, "{\"holds\": false}", "as stated", "qwen3.8-flash"));
    }

    // Requirement: Word overlap checks the required statements; a disagreement waits for the second judge
    @Test
    void aRequiredStatementOnWhichWordOverlapDisagreesWaits() {
        jdbcTemplate.update("UPDATE chat_message SET content = 'Nothing to report.' WHERE session_id = ? "
                + "AND role = 'assistant' AND content LIKE 'The refund%'", sessions.get("Q-2"));

        UUID scoring = UUID.fromString(awaitFinished(service.startScoring(run)).getId());

        assertThat(jdbcTemplate.queryForList("SELECT judge_verdict, judge_reason, overlap, verdict, decided_by "
                + "FROM eval_verdict WHERE scoring_id = ? AND case_id = ? AND kind = 'REQUIRED' ORDER BY position",
                scoring, cases.get("Q-2")))
                .allSatisfy(row -> assertThat(row).containsEntry("judge_verdict", true)
                        .containsEntry("judge_reason", "as stated").containsEntry("overlap", false)
                        .containsEntry("verdict", null).containsEntry("decided_by", null));
    }

    // Scenario: The answering model cannot judge
    @Test
    void aRunWhoseAgentUsedTheJudgesModelIsRefused() {
        UUID own = insertRun("qwen3.8-flash", "COMPLETED");

        assertThatThrownBy(() -> service.startScoring(own))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessageContaining("qwen3.8-flash");
        assertThat(countRows("eval_scoring", "run_id = ?", own)).isZero();
    }

    @Test
    void onlyACompletedAgenticRunIsScored() {
        UUID stopped = insertRun("deepseek-chat", "STOPPED");
        UUID retrieval = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, finished_at)
                VALUES (?, '["naive"]', '[3]', '{}', 'COMPLETED', 1, now()) RETURNING id""", UUID.class, dataset);

        assertThatThrownBy(() -> service.startScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
        for (UUID refused : List.of(stopped, retrieval)) {
            assertThatThrownBy(() -> service.startScoring(refused))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        }
        assertThat(countRows("eval_scoring", "true")).isZero();
    }

    // Scenario: Going on after an outage
    @Test
    void anOutageFailsTheScoringNamingTheCaseAndAResumeScoresOnlyWhatIsLeft() {
        judge.outageFor = "Question Q-2";

        EvalScoringVO failed = awaitFinished(service.startScoring(run));

        assertThat(failed.getStatus()).isEqualTo(Status.FAILED);
        assertThat(failed.getReason()).startsWith("Case Q-2: ");
        assertThat(failed.getCasesDone()).isEqualTo(1);
        assertThat(judge.judged).containsExactly("Question Q-1");
        UUID scoring = UUID.fromString(failed.getId());
        assertThat(countRows("eval_verdict", "scoring_id = ? AND verdict IS NULL", scoring)).isZero();

        judge.outageFor = null;
        assertThat(service.resumeScoring(scoring).getStatus()).isEqualTo(Status.RUNNING);
        EvalScoringVO done = awaitFinished(failed);

        assertThat(done.getStatus()).isEqualTo(Status.COMPLETED);
        assertThat(done.getReason()).isNull();
        assertThat(done.getCasesDone()).isEqualTo(4);
        assertThat(judge.judged).containsExactly("Question Q-1", "Question Q-2", "Question Q-4");
        assertThat(countRows("eval_answer_score", "scoring_id = ?", scoring)).isEqualTo(4);
        assertThatThrownBy(() -> service.resumeScoring(scoring))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
    }

    // Requirement: A scoring that ends early can go on (a stop)
    @Test
    void aStopEndsTheScoringBeforeItsNextCaseAndKeepsWhatItScored() {
        judge.entered = new CountDownLatch(1);
        judge.release = new CountDownLatch(1);
        EvalScoringVO started = service.startScoring(run);
        await(judge.entered);

        assertThat(service.stopScoring(UUID.fromString(started.getId())).getStatus()).isEqualTo(Status.RUNNING);
        judge.release.countDown();
        EvalScoringVO stopped = awaitFinished(started);

        assertThat(stopped.getStatus()).isEqualTo(Status.STOPPED);
        assertThat(stopped.getCasesDone()).isEqualTo(1);
        assertThat(service.stopScoring(UUID.fromString(started.getId()))).isEqualTo(stopped);
        assertThatThrownBy(() -> service.stopScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Scenario: Another prompt cannot finish it
    @Test
    void aScoringOfAnotherPromptVersionOrJudgeCannotBeResumed() {
        judge.outageFor = "Question Q-1";
        UUID scoring = UUID.fromString(awaitFinished(service.startScoring(run)).getId());
        judge.outageFor = null;

        jdbcTemplate.update("UPDATE eval_scoring SET prompt_version = ? WHERE id = ?", JudgePrompts.VERSION + 1,
                scoring);
        Map<String, Object> before = scoringRow(scoring);
        assertThatThrownBy(() -> service.resumeScoring(scoring))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessageContaining("version");
        assertThat(scoringRow(scoring)).isEqualTo(before);

        jdbcTemplate.update("UPDATE eval_scoring SET prompt_version = ?, judge_model = 'gemini-3.8-flash' "
                + "WHERE id = ?", JudgePrompts.VERSION, scoring);
        assertThatThrownBy(() -> service.resumeScoring(scoring))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessageContaining("gemini-3.8-flash");
        assertThat(scoringRow(scoring)).containsEntry("status", "FAILED");
        assertThatThrownBy(() -> service.resumeScoring(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    // Requirement: One run at a time, never during an import (a scoring is one of them)
    @Test
    void whileAScoringRunsNoOtherScoringRunOrImportStarts() {
        judge.entered = new CountDownLatch(1);
        judge.release = new CountDownLatch(1);
        EvalScoringVO running = service.startScoring(run);
        await(judge.entered);
        int runsBefore = countRows("eval_run", "true");

        assertThatThrownBy(() -> service.startScoring(run))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is already running.");
        // Scenario: A run while a scoring runs
        assertThatThrownBy(() -> runs.startRun(StartEvalRunRequest.builder().datasetId(dataset)
                        .strategies(List.of("naive")).kValues(List.of(3)).build()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is running; start the evaluation run when it has finished.");
        assertThatThrownBy(() -> imports.startImport())
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("An answer scoring is running; start the import when it has finished.");
        assertThat(countRows("eval_scoring", "run_id = ?", run)).isEqualTo(1);
        assertThat(countRows("eval_run", "true")).isEqualTo(runsBefore);

        judge.release.countDown();
        assertThat(awaitFinished(running).getStatus()).isEqualTo(Status.COMPLETED);
    }

    @Test
    void aScoringWhileAnImportRunsIsRefusedNamingTheImport() {
        UUID held = work.start(BackgroundWork.Kind.IMPORT, "unused", id -> true, UUID::randomUUID);
        try {
            assertThatThrownBy(() -> service.startScoring(run))
                    .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                    .hasMessage("A benchmark import is running; start the scoring when it has finished.");
        } finally {
            work.finished(held);
        }
        assertThat(countRows("eval_scoring", "true")).isZero();
    }

    // Scenario: A run interrupted by a restart (a scoring left RUNNING)
    @Test
    void aScoringLeftRunningByARestartIsMarkedFailedWhenTheNextRunOrScoringStarts() {
        UUID left = leftRunning();

        EvalScoringVO next = awaitFinished(service.startScoring(run));

        assertThat(scoringRow(left)).containsEntry("status", "FAILED")
                .containsEntry("reason", "Interrupted: the backend stopped while the scoring ran.");
        assertThat(next.getStatus()).isEqualTo(Status.COMPLETED);

        UUID another = leftRunning();
        UUID started = UUID.fromString(runs.startRun(StartEvalRunRequest.builder().datasetId(dataset)
                .strategies(List.of("naive")).kValues(List.of(3)).build()).getId());
        assertThat(scoringRow(another)).containsEntry("status", "FAILED");
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        while (runs.getRun(started).getStatus() == EvalRunVO.Status.RUNNING && Instant.now().isBefore(deadline)) {
            sleep();
        }
        assertThat(runs.getRun(started).getStatus()).isNotEqualTo(EvalRunVO.Status.RUNNING);
    }

    private UUID leftRunning() {
        return jdbcTemplate.queryForObject("INSERT INTO eval_scoring (run_id, judge_model, prompt_version, status, "
                + "cases_total) VALUES (?, 'qwen3.8-flash', 1, 'RUNNING', 4) RETURNING id", UUID.class, run);
    }

    private UUID insertRun(String model, String status) {
        String agentJson = "{\"id\": \"" + agent + "\", \"name\": \"a\", \"model\": \"" + model + "\", "
                + "\"toolPacks\": [\"payment_platform\"], \"maxModelCalls\": 12, \"maxToolCalls\": 30}";
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, finished_at)
                VALUES (?, 'AGENTIC', ?, ?::jsonb, '["agentic"]', '[3, 5, 10]', '{}', ?, 5, now()) RETURNING id""",
                UUID.class, dataset, agent, agentJson, status);
    }

    /** A case answered with both required statements, after one search that returned one guide section. */
    private void answered(String externalId) {
        endedWith(externalId, "ANSWERED", "The refund was declined. The card had expired.", null);
    }

    private void endedWith(String externalId, String outcome, String reply, String reason) {
        UUID evalCase = jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source, required_assertions, negative_assertions,
                                       required_tools, expected_hops)
                VALUES (?, ?, ?, 'MULTI_SOURCE', 1, 'DEV', 'ALIGNED', 'MANUAL',
                        '[{"assertionId": "a1", "text": "The refund was declined"},
                          {"assertionId": "a2", "text": "The card had expired"}]',
                        '["The refund went through"]', '["search_guides", "query_payments"]',
                        '[{"step": 1, "tools": ["search_guides"]},
                          {"step": 2, "operations": ["query_payments.get_payment"]}]')
                RETURNING id""", UUID.class, dataset, externalId, "Question " + externalId);
        cases.put(externalId, evalCase);
        UUID session = jdbcTemplate.queryForObject("INSERT INTO chat_session (agent_id, title, eval_run_id) "
                + "VALUES (?, ?, ?) RETURNING id", UUID.class, agent, externalId, run);
        sessions.put(externalId, session);
        UUID question = message(session, "user", "Question " + externalId, null);
        message(session, "assistant", "", "{\"toolCalls\": [{\"id\": \"c1\", \"type\": \"function\", \"name\": \""
                + KnowledgeTools.SEARCH + "\", \"arguments\": \"{}\"}]}");
        UUID tool = message(session, "tool", "Section text about refunds.", "{\"toolResponse\": {\"id\": \"c1\", "
                + "\"name\": \"" + KnowledgeTools.SEARCH + "\", \"responseData\": \"x\"}}");
        retrievalLog.record(RetrievalLogEntry.knowledgeTool(session, question, tool, "AGENTIC", KnowledgeTools.SEARCH,
                "hybrid", "refund", MetadataFilter.NONE, List.of(guides), List.of(new RetrievedChunk(UUID.randomUUID(),
                        UUID.randomUUID(), guides, "Refunds", List.of(), "Section text about refunds.", "guide.md",
                        "guides", 1, null, null)), 1));
        if (outcome.equals("ASKED_USER")) {
            message(session, "assistant", "I found the refund.", null);
        }
        if (!reply.isEmpty()) {
            message(session, "assistant", reply, outcome.equals("ASKED_USER")
                    ? "{\"askUser\": {\"missingFields\": [\"account\"], \"question\": \"" + reply + "\"}}" : null);
        }
        jdbcTemplate.update("""
                INSERT INTO eval_agent_case (run_id, case_id, session_id, outcome, reason, model_calls, tool_calls,
                                             tool_result_chars, records_returned, records_relevant)
                VALUES (?, ?, ?, ?, ?, 2, 1, 27, '[]', '[]')""", run, evalCase, session, outcome, reason);
    }

    private UUID message(UUID session, String role, String content, String metadata) {
        return jdbcTemplate.queryForObject("INSERT INTO chat_message (session_id, role, content, metadata) "
                + "VALUES (?, ?, ?, ?::jsonb) RETURNING id", UUID.class, session, role, content, metadata);
    }

    private Map<String, Object> score(UUID scoring, String externalId) {
        return jdbcTemplate.queryForMap("SELECT answered, claims::text AS claims, faithfulness::text AS faithfulness, "
                + "relevancy::text AS relevancy, tools_used::text AS tools_used, steps::text AS steps, "
                + "calls_wasted::text AS calls_wasted, only_support_cases FROM eval_answer_score "
                + "WHERE scoring_id = ? AND case_id = ?", scoring, cases.get(externalId));
    }

    private Map<String, Object> scoringRow(UUID scoring) {
        return jdbcTemplate.queryForMap("SELECT status, reason, cases_done, judge_model, prompt_version, finished_at "
                + "FROM eval_scoring WHERE id = ?", scoring);
    }

    private static Map<String, Object> verdict(String kind, int position, Boolean judgeVerdict, Boolean overlap,
                                               String verdict, String reason, String decidedBy) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("kind", kind);
        row.put("position", position);
        row.put("judge_verdict", judgeVerdict);
        row.put("overlap", overlap);
        row.put("verdict", verdict);
        row.put("reason", reason);
        row.put("decided_by", decidedBy);
        return row;
    }

    private EvalScoringVO awaitFinished(EvalScoringVO scoring) {
        UUID id = UUID.fromString(scoring.getId());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(60));
        Map<String, Object> row = scoringRow(id);
        while ("RUNNING".equals(row.get("status")) && Instant.now().isBefore(deadline)) {
            sleep();
            row = scoringRow(id);
        }
        return EvalScoringFacadeServiceImpl.toVO(scoringMapper.selectById(id));
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep() {
        try {
            Thread.sleep(20);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

}
