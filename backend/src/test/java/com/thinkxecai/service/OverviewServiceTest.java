package com.thinkxecai.service;

import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.OverviewVO;
import com.thinkxecai.service.impl.OverviewServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** Spec overview: the summary the overview page reads (ADR 105). */
class OverviewServiceTest extends ServiceTestSupport {

    @Autowired
    private OverviewService service;

    /** The summary counts every row, so each test starts from an empty app; the test transaction rolls it back. */
    @BeforeEach
    void anEmptyApp() {
        jdbcTemplate.update("DELETE FROM eval_dataset");
        jdbcTemplate.update("DELETE FROM chat_session");
        jdbcTemplate.update("DELETE FROM agent");
        jdbcTemplate.update("DELETE FROM knowledge_base");
    }

    // Scenario: An empty app
    @Test
    void anEmptyAppHasZeroCountsAndNoLatestEvaluation() {
        OverviewVO overview = service.read();

        assertThat(overview.agents().total()).isZero();
        assertThat(overview.agents().byMode()).containsExactly(Map.entry("AGENTIC", 0), Map.entry("HYBRID", 0),
                Map.entry("NAIVE", 0));
        assertThat(overview.agents().items()).isEmpty();
        assertThat(overview.chats().total()).isZero();
        assertThat(overview.chats().recent()).isEmpty();
        assertThat(overview.knowledgeBases().total()).isZero();
        assertThat(overview.knowledgeBases().documents()).isZero();
        assertThat(overview.knowledgeBases().items()).isEmpty();
        assertThat(overview.evaluation().datasets()).isZero();
        assertThat(overview.evaluation().latestRun()).isNull();
        assertThat(overview.evaluation().latestScoring()).isNull();
    }

    // Scenario: Agents of two modes
    @Test
    void agentsAreCountedByModeAndListedNewestFirst() {
        UUID oldest = agent("Plain", "NAIVE", 3);
        UUID middle = agent("Docs", "HYBRID", 2);
        UUID newest = agent("Release", "HYBRID", 1);

        OverviewVO.AgentsVO agents = service.read().agents();

        assertThat(agents.total()).isEqualTo(3);
        assertThat(agents.byMode()).containsExactly(Map.entry("AGENTIC", 0), Map.entry("HYBRID", 2),
                Map.entry("NAIVE", 1));
        assertThat(agents.items()).extracting(OverviewVO.AgentItemVO::id, OverviewVO.AgentItemVO::name,
                OverviewVO.AgentItemVO::ragMode).containsExactly(
                tuple(newest.toString(), "Release", "HYBRID"), tuple(middle.toString(), "Docs", "HYBRID"),
                tuple(oldest.toString(), "Plain", "NAIVE"));
    }

    // Scenarios: Evaluation sessions are not chats; A chat whose agent was deleted
    @Test
    void theFiveChatsChangedLastAreListedWithoutEvaluationSessions() {
        UUID agent = agent("Docs", "HYBRID", 1);
        UUID[] chats = new UUID[7];
        for (int i = 0; i < 7; i++) {
            chats[i] = chat(i == 6 ? null : agent, "Chat " + i, 7 - i);
        }
        UUID evaluationSession = insertEvaluationSession(agent, "Q-1");
        jdbcTemplate.update("UPDATE chat_session SET updated_at = now() WHERE id = ?", evaluationSession);

        OverviewVO.ChatsVO overview = service.read().chats();

        assertThat(overview.total()).isEqualTo(7);
        assertThat(overview.recent()).extracting(OverviewVO.ChatItemVO::title).containsExactly(
                "Chat 6", "Chat 5", "Chat 4", "Chat 3", "Chat 2");
        assertThat(overview.recent().get(0).agentId()).as("its agent was never set, as after a delete").isNull();
        assertThat(overview.recent().get(0).agentName()).isNull();
        assertThat(overview.recent().get(1)).extracting(OverviewVO.ChatItemVO::id, OverviewVO.ChatItemVO::agentId,
                OverviewVO.ChatItemVO::agentName).containsExactly(chats[5].toString(), agent.toString(), "Docs");
    }

    @Test
    void aChatWhoseAgentIsDeletedKeepsItsPlaceWithoutAnAgent() {
        UUID agent = agent("Gone", "NAIVE", 1);
        chat(agent, "Orphan", 1);
        jdbcTemplate.update("DELETE FROM agent WHERE id = ?", agent);

        OverviewVO.ChatItemVO chat = service.read().chats().recent().get(0);

        assertThat(chat.title()).isEqualTo("Orphan");
        assertThat(chat.agentId()).isNull();
        assertThat(chat.agentName()).isNull();
    }

    @Test
    void readsEveryPartFromOneSnapshot() throws NoSuchMethodException {
        Transactional tx = OverviewServiceImpl.class.getMethod("read").getAnnotation(Transactional.class);

        assertThat(tx.readOnly()).isTrue();
        assertThat(tx.isolation()).as("READ COMMITTED would give each query its own snapshot")
                .isEqualTo(Isolation.REPEATABLE_READ);
    }

    // Scenario: A knowledge base with no documents
    @Test
    void eachKnowledgeBaseIsListedByNameWithItsDocumentsAndSections() {
        // Ids in the opposite order to the names, so only an order by name lists Archive first.
        UUID handbook = knowledgeBaseWithId("00000000-0000-0000-0000-000000000001", "Handbook");
        UUID empty = knowledgeBaseWithId("00000000-0000-0000-0000-000000000002", "Archive");
        UUID first = insertDocument(handbook, "a.md");
        UUID second = insertDocument(handbook, "b.md");
        insertDocument(handbook, "c.md");
        chunk(handbook, first);
        chunk(handbook, first);
        chunk(handbook, second);

        OverviewVO.KnowledgeBasesVO kbs = service.read().knowledgeBases();

        assertThat(kbs.total()).isEqualTo(2);
        assertThat(kbs.documents()).as("not the number of knowledge bases").isEqualTo(3);
        assertThat(kbs.items()).extracting(OverviewVO.KnowledgeBaseItemVO::id, OverviewVO.KnowledgeBaseItemVO::name,
                OverviewVO.KnowledgeBaseItemVO::documents, OverviewVO.KnowledgeBaseItemVO::sections).containsExactly(
                tuple(empty.toString(), "Archive", 0, 0), tuple(handbook.toString(), "Handbook", 3, 3));
    }

    // Scenarios: A run with no scoring; The newest of several datasets' runs
    @Test
    void theLatestRunIsTheNewestOfAnyDatasetAndARetrievalRunHasNoAgent() {
        UUID first = dataset("First");
        UUID second = dataset("Second");
        run(first, null, 3);
        UUID latest = run(second, null, 1);
        run(first, null, 2);

        OverviewVO.EvaluationVO evaluation = service.read().evaluation();

        assertThat(evaluation.datasets()).isEqualTo(2);
        assertThat(evaluation.latestScoring()).isNull();
        OverviewVO.LatestRunVO run = evaluation.latestRun();
        assertThat(run).isNotNull();
        assertThat(run.id()).isEqualTo(latest.toString());
        assertThat(run.datasetId()).isEqualTo(second.toString());
        assertThat(run.datasetName()).isEqualTo("Second");
        assertThat(run.kind()).isEqualTo(EvalRunVO.Kind.RETRIEVAL);
        assertThat(run.agentName()).isNull();
        assertThat(run.ragMode()).isNull();
        assertThat(run.status()).isEqualTo(EvalRunVO.Status.COMPLETED);
        assertThat(run.casesDone()).isEqualTo(2);
        assertThat(run.casesTotal()).isEqualTo(3);
    }

    @Test
    void anAgentRunShowsItsAgentAsItWasRun() {
        UUID run = run(dataset("Benchmark"), "Investigator", 1);
        jdbcTemplate.update("DELETE FROM agent");

        OverviewVO.LatestRunVO latest = service.read().evaluation().latestRun();

        assertThat(latest.id()).isEqualTo(run.toString());
        assertThat(latest.kind()).isEqualTo(EvalRunVO.Kind.AGENT);
        assertThat(latest.agentName()).isEqualTo("Investigator");
        assertThat(latest.ragMode()).isEqualTo("HYBRID");
    }

    @Test
    void theLatestScoringHasItsReportsOverallFiguresOnceCompleted() {
        UUID dataset = dataset("Benchmark");
        UUID run = run(dataset, "Investigator", 1);
        UUID passing = evalCase(dataset, "Q-1");
        UUID failing = evalCase(dataset, "Q-2");
        UUID older = scoring(run, "COMPLETED", 2);
        UUID completed = scoring(run, "COMPLETED", 1);
        score(completed, passing, true);
        score(completed, failing, false);

        OverviewVO.LatestScoringVO latest = service.read().evaluation().latestScoring();

        assertThat(latest.id()).isEqualTo(completed.toString()).isNotEqualTo(older.toString());
        assertThat(latest.runId()).isEqualTo(run.toString());
        assertThat(latest.status()).isEqualTo(EvalScoringVO.Status.COMPLETED);
        assertThat(latest.passRate()).isEqualTo(0.5);
        assertThat(latest.faithfulness()).isEqualTo(1.0);
        assertThat(latest.relevancy()).isEqualTo(0.5);
    }

    @Test
    void aRunningScoringHasNoFiguresYet() {
        UUID run = run(dataset("Benchmark"), "Investigator", 1);
        scoring(run, "COMPLETED", 2);
        UUID running = scoring(run, "RUNNING", 1);

        OverviewVO.LatestScoringVO stillRunning = service.read().evaluation().latestScoring();
        assertThat(stillRunning.id()).isEqualTo(running.toString());
        assertThat(stillRunning.status()).isEqualTo(EvalScoringVO.Status.RUNNING);
        assertThat(stillRunning.passRate()).as("a running scoring has no report yet").isNull();
        assertThat(stillRunning.faithfulness()).isNull();
        assertThat(stillRunning.relevancy()).isNull();
    }

    private UUID agent(String name, String ragMode, int hoursAgo) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO agent (name, model, rag_mode, created_at)
                VALUES (?, 'deepseek-flash', ?, now() - make_interval(hours => ?)) RETURNING id""", UUID.class,
                name, ragMode, hoursAgo);
    }

    private UUID chat(UUID agentId, String title, int hoursAgo) {
        UUID id = insertChatSession(agentId, title);
        jdbcTemplate.update("UPDATE chat_session SET updated_at = now() - make_interval(hours => ?) WHERE id = ?",
                hoursAgo, id);
        return id;
    }

    private void chunk(UUID kb, UUID document) {
        float[] vector = unitVector(0f);
        jdbcTemplate.update("INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content, embedding) "
                + "VALUES (?, ?, 'Intro', '', ?::vector)", kb, document, Arrays.toString(vector));
    }

    private UUID dataset(String name) {
        return jdbcTemplate.queryForObject("INSERT INTO eval_dataset (name, source) VALUES (?, 'MANUAL') RETURNING id",
                UUID.class, name);
    }

    /** A completed run, 2 of 3 cases done: an agent run of a Hybrid agent named {@code agentName}, or retrieval. */
    private UUID run(UUID datasetId, String agentName, int hoursAgo) {
        UUID agentId = agentName == null ? null : UUID.randomUUID();
        String agentJson = agentName == null ? null : "{\"id\": \"" + agentId + "\", \"name\": \""
                + agentName + "\", \"ragMode\": \"HYBRID\", \"model\": \"deepseek-flash\", \"toolPacks\": []}";
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, cases_done, started_at, finished_at)
                VALUES (?, ?, ?, ?::jsonb, '["hybrid"]', '[3, 5, 10]', '{}', 'COMPLETED', 3, 2,
                        now() - make_interval(hours => ?), now())
                RETURNING id""", UUID.class, datasetId, agentName == null ? "RETRIEVAL" : "AGENT", agentId, agentJson,
                hoursAgo);
    }

    private UUID evalCase(UUID datasetId, String externalId) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source, required_assertions, negative_assertions)
                VALUES (?, ?, 'A question', 'SIMPLE_RETRIEVAL', 2, 'TEST', 'ALIGNED', 'MANUAL',
                        '["The refund was declined"]', '[]')
                RETURNING id""", UUID.class, datasetId, externalId);
    }

    private UUID scoring(UUID run, String status, int hoursAgo) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_scoring (run_id, status, cases_total, started_at, finished_at)
                VALUES (?, ?, 2, now() - make_interval(hours => ?), CASE WHEN ? = 'RUNNING' THEN NULL ELSE now() END)
                RETURNING id""", UUID.class, run, status, hoursAgo, status);
    }

    /** An answered, judged case: faithful, relevant only when it {@code passes}, its one statement holding then. */
    private void score(UUID scoring, UUID evalCase, boolean passes) {
        jdbcTemplate.update("""
                INSERT INTO eval_answer_score (scoring_id, case_id, answered, judged_by, claims, faithfulness,
                                               relevancy)
                VALUES (?, ?, true, 'judge', '[]', '{"counted": 1, "total": 1}', ?::jsonb)""", scoring, evalCase,
                passes ? "{\"counted\": 1, \"total\": 1}" : "{\"counted\": 0, \"total\": 1}");
        jdbcTemplate.update("""
                INSERT INTO eval_verdict (scoring_id, case_id, kind, position, judge_verdict, judge_reason, overlap,
                                          verdict, reason, decided_by)
                VALUES (?, ?, 'REQUIRED', 0, ?, 'as stated', ?, ?, 'as stated', 'judge')""", scoring, evalCase,
                passes, passes, passes);
    }

    private UUID knowledgeBaseWithId(String id, String name) {
        return jdbcTemplate.queryForObject("INSERT INTO knowledge_base (id, name) VALUES (?::uuid, ?) RETURNING id",
                UUID.class, id, name);
    }
}
