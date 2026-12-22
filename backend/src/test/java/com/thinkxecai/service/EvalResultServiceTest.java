package com.thinkxecai.service;

import com.thinkxecai.evaluation.metric.SetScores;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.AgentCaseOutcome;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.ChunkRefVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.AgenticCaseVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.CaseResultVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.RankedSectionVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.RelevantSectionVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.ReturnedRecordVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A run's results per case (spec evaluation, ADR 080), read from results this test stores itself, so every rank and
 * metric is chosen: the run used strategy {@code naive} with k 1 and 3, and stored rankings of 3 sections.
 */
class EvalResultServiceTest extends ServiceTestSupport {

    @Autowired
    private EvalResultService results;

    private UUID dataset;
    private UUID run;
    private UUID fees;
    private UUID refunds;
    private UUID hours;
    private UUID photos;

    /**
     * Q-1: ranked fees, refunds, hours; relevant refunds (rank 2): recall 0 at k 1, 1 at k 3. Q-2: no aligned evidence,
     * not measured. Q-3: ranked photos, fees, hours; relevant photos (rank 1): recall 1 at both.
     */
    @BeforeEach
    void storedResults() {
        dataset = jdbcTemplate.queryForObject("""
                INSERT INTO eval_dataset (name, source, release_id, manifest_sha256)
                VALUES ('release-a', 'BENCHMARK', 'release-a', 'sha-a') RETURNING id""", UUID.class);
        UUID kb = insertKnowledgeBase("release-a · policies");
        UUID document = insertDocument(kb, "deposits.md");
        fees = insertChunk(kb, document, "Station fees");
        refunds = insertChunk(kb, document, "Deposit refunds");
        hours = insertChunk(kb, document, "Opening hours");
        photos = insertChunk(kb, document, "Damage photos");
        run = insertRun("COMPLETED");

        storeResult(insertCase("Q-1", "MULTI_HOP"), List.of(fees, refunds, hours), List.of(refunds), """
                {"1": {"recall": 0.0, "precision": 0.0, "mrr": 0.0, "ndcg": 0.0},
                 "3": {"recall": 1.0, "precision": 0.3333, "mrr": 0.5, "ndcg": 0.6309}}""");
        storeResult(insertCase("Q-2", "SIMPLE_RETRIEVAL"), List.of(hours, fees, refunds), List.of(), null);
        storeResult(insertCase("Q-3", "SIMPLE_RETRIEVAL"), List.of(photos, fees, hours), List.of(photos), """
                {"1": {"recall": 1.0, "precision": 1.0, "mrr": 1.0, "ndcg": 1.0},
                 "3": {"recall": 1.0, "precision": 0.3333, "mrr": 1.0, "ndcg": 1.0}}""");
    }

    // Scenario: A hit is marked in the ranking
    @Test
    void aHitIsMarkedAndItsRankGiven() {
        EvalCaseResultsVO read = results.getCaseResults(run, "naive", 3, false);

        assertThat(read.k()).isEqualTo(3);
        assertThat(read.cases()).extracting(CaseResultVO::externalId).containsExactly("Q-1", "Q-2", "Q-3");
        CaseResultVO q1 = read.cases().get(0);
        assertThat(q1.question()).isEqualTo("q Q-1");
        assertThat(q1.agentic()).isNull();
        assertThat(q1.questionType()).isEqualTo(QuestionType.MULTI_HOP);
        assertThat(q1.split()).isEqualTo(CaseSplit.DEV);
        assertThat(q1.measured()).isTrue();
        assertThat(q1.ranked()).containsExactly(
                new RankedSectionVO(1, ref(fees, "Station fees"), false),
                new RankedSectionVO(2, ref(refunds, "Deposit refunds"), true),
                new RankedSectionVO(3, ref(hours, "Opening hours"), false));
        assertThat(q1.relevant()).containsExactly(new RelevantSectionVO(ref(refunds, "Deposit refunds"), 2));
        assertThat(q1.metrics()).containsExactly(Map.entry("recall", 1.0), Map.entry("precision", 0.3333),
                Map.entry("mrr", 0.5), Map.entry("ndcg", 0.6309));
    }

    // Scenario: A hit is marked in the ranking (each strategy reads only its own results)
    @Test
    void eachStrategyReadsOnlyItsOwnResults() {
        jdbcTemplate.update("UPDATE eval_run SET strategies = '[\"naive\", \"hybrid\"]' WHERE id = ?", run);
        UUID q1 = jdbcTemplate.queryForObject("SELECT id FROM eval_case WHERE external_id = 'Q-1'", UUID.class);
        jdbcTemplate.update("""
                INSERT INTO eval_result (run_id, case_id, strategy, retrieved, relevant, metrics)
                VALUES (?, ?, 'hybrid', ?::jsonb, ?::jsonb, ?::jsonb)""", run, q1, json(List.of(refunds, hours, fees)),
                json(List.of(refunds)), """
                {"1": {"recall": 1.0, "precision": 1.0, "mrr": 1.0, "ndcg": 1.0},
                 "3": {"recall": 1.0, "precision": 0.3333, "mrr": 1.0, "ndcg": 1.0}}""");

        EvalCaseResultsVO naive = results.getCaseResults(run, "naive", 3, false);
        assertThat(naive.cases()).extracting(CaseResultVO::externalId).containsExactly("Q-1", "Q-2", "Q-3");
        assertThat(naive.cases().get(0).ranked().get(0).chunk()).isEqualTo(ref(fees, "Station fees"));
        EvalCaseResultsVO hybrid = results.getCaseResults(run, "hybrid", 3, false);
        assertThat(hybrid.strategy()).isEqualTo("hybrid");
        assertThat(hybrid.cases()).extracting(CaseResultVO::externalId).containsExactly("Q-1");
        assertThat(hybrid.cases().get(0).ranked().get(0).chunk()).isEqualTo(ref(refunds, "Deposit refunds"));
        assertThat(hybrid.cases().get(0).metrics()).containsEntry("mrr", 1.0);
    }

    // Scenario: A failed Agentic case is listed (in the order of external ids, next to cases that ended)
    @Test
    void anAgenticRunsCasesSayHowTheyWentAndAFailedOneIsListed() {
        UUID session = insertChatSession(insertAgent("Support"), "Q-1");
        jdbcTemplate.update("UPDATE eval_run SET kind = 'AGENT', agent_id = gen_random_uuid(), agent = '{}' "
                + "WHERE id = ?", run);
        jdbcTemplate.update("DELETE FROM eval_result WHERE run_id = ? AND case_id = "
                + "(SELECT id FROM eval_case WHERE dataset_id = ? AND external_id = 'Q-2')", run, dataset);
        agentCase("Q-1", session, "ANSWERED", null, 1900, 3400, "[\"r:2\", \"r:9\"]", "[\"r:1\", \"r:2\"]",
                "{\"recall\": 1.0, \"precision\": 0.25}", "{\"recall\": 0.5, \"precision\": 0.75}");
        agentCase("Q-2", session, "FAILED", "The model is down", null, null, "[\"r:7\"]", "[]", null, null);
        agentCase("Q-3", null, "ASKED_USER", null, null, null, "[]", "[]", null, null);

        List<CaseResultVO> cases = results.getCaseResults(run, "naive", 3, false).cases();

        assertThat(cases).extracting(CaseResultVO::externalId).containsExactly("Q-1", "Q-2", "Q-3");
        assertThat(cases.get(0).ranked()).hasSize(3);
        assertThat(cases.get(0).agentic()).isEqualTo(new AgenticCaseVO(AgentCaseOutcome.ANSWERED, null, 2, 3, 1900, 3400,
                812, new SetScores(1.0, 0.25), new SetScores(0.5, 0.75),
                List.of(new ReturnedRecordVO("r:2", true), new ReturnedRecordVO("r:9", false)), List.of("r:1", "r:2"),
                session.toString(), 0));
        CaseResultVO failed = cases.get(1);
        assertThat(failed.question()).isEqualTo("q Q-2");
        assertThat(failed.questionType()).isEqualTo(QuestionType.SIMPLE_RETRIEVAL);
        assertThat(failed.difficulty()).isEqualTo(2);
        assertThat(failed.split()).isEqualTo(CaseSplit.DEV);
        assertThat(failed.measured()).isFalse();
        assertThat(failed.metrics()).isNull();
        assertThat(failed.ranked()).isEmpty();
        assertThat(failed.relevant()).isEmpty();
        assertThat(failed.agentic()).isEqualTo(new AgenticCaseVO(AgentCaseOutcome.FAILED, "The model is down", 2, 3, null,
                null, 812, null, null, List.of(new ReturnedRecordVO("r:7", false)), List.of(), session.toString(), 0));
        assertThat(cases.get(2).agentic().sessionId()).isNull();
        // A failed case was not measured, so it is no miss.
        assertThat(results.getCaseResults(run, "naive", 1, true).cases()).extracting(CaseResultVO::externalId)
                .containsExactly("Q-1");
    }

    // Each repeat of a case is listed, its repeats in order, with the turns it took (ADR 100)
    @Test
    void anAgentRunListsEachRepeatOfACaseWithItsTurns() {
        jdbcTemplate.update("UPDATE eval_run SET kind = 'AGENT', agent_id = gen_random_uuid(), agent = '{}', "
                + "repeats = 2 WHERE id = ?", run);
        agentCase("Q-1", null, "ANSWERED", null, null, null, "[]", "[]", null, null);
        agentCase("Q-2", null, "ANSWERED", null, null, null, "[]", "[]", null, null);
        agentCase("Q-3", null, "ANSWERED", null, null, null, "[]", "[]", null, null);
        jdbcTemplate.update("""
                INSERT INTO eval_result (run_id, case_id, strategy, repeat, retrieved, relevant, metrics)
                SELECT run_id, case_id, strategy, 2, retrieved, relevant, metrics FROM eval_result
                WHERE run_id = ? AND case_id = (SELECT id FROM eval_case WHERE dataset_id = ? AND external_id = 'Q-1')""",
                run, dataset);
        jdbcTemplate.update("""
                INSERT INTO eval_agent_case (run_id, case_id, repeat, turns, outcome, model_calls, tool_calls,
                                             tool_result_chars, records_returned, records_relevant)
                SELECT ?, id, 2, 2, 'ASKED_USER', 1, 1, 0, '[]', '[]'
                FROM eval_case WHERE dataset_id = ? AND external_id = 'Q-1'""", run, dataset);

        List<CaseResultVO> cases = results.getCaseResults(run, "naive", 3, false).cases();

        assertThat(cases).extracting(result -> result.externalId() + " " + result.repeat())
                .containsExactly("Q-1 1", "Q-1 2", "Q-2 1", "Q-3 1");
        assertThat(cases.get(0).agentic().turns()).isZero();
        assertThat(cases.get(1).agentic().outcome()).isEqualTo(AgentCaseOutcome.ASKED_USER);
        assertThat(cases.get(1).agentic().turns()).isEqualTo(2);
    }

    // Scenario: A section found only beyond k
    @Test
    void aRelevantSectionBeyondKHasNoRank() {
        CaseResultVO q1 = results.getCaseResults(run, "naive", 1, false).cases().get(0);

        assertThat(q1.ranked()).containsExactly(new RankedSectionVO(1, ref(fees, "Station fees"), false));
        assertThat(q1.relevant()).containsExactly(new RelevantSectionVO(ref(refunds, "Deposit refunds"), null));
        assertThat(q1.metrics()).containsEntry("recall", 0.0);
    }

    @Test
    void aCaseNotMeasuredHasNoMetricsAndNoRelevantSections() {
        CaseResultVO q2 = results.getCaseResults(run, "naive", 3, false).cases().get(1);

        assertThat(q2.measured()).isFalse();
        assertThat(q2.metrics()).isNull();
        assertThat(q2.relevant()).isEmpty();
        assertThat(q2.ranked()).hasSize(3).noneMatch(RankedSectionVO::relevant);
    }

    // Scenario: A ranked section that was deleted since
    @Test
    void aSectionNoLongerStoredKeepsItsRankWithoutNames() {
        jdbcTemplate.update("DELETE FROM chunk_bge_m3 WHERE id = ?", fees);

        CaseResultVO q1 = results.getCaseResults(run, "naive", 3, false).cases().get(0);

        assertThat(q1.ranked().get(0)).isEqualTo(new RankedSectionVO(1,
                new ChunkRefVO(fees.toString(), null, null, null), false));
        assertThat(q1.metrics()).containsEntry("recall", 1.0);
    }

    // Scenario: Only the misses
    @Test
    void missesOnlyKeepsTheMeasuredCasesWithRecallZeroAtK() {
        assertThat(results.getCaseResults(run, "naive", 1, true).cases()).extracting(CaseResultVO::externalId)
                .containsExactly("Q-1");
        EvalCaseResultsVO atThree = results.getCaseResults(run, "naive", 3, true);
        assertThat(atThree.missesOnly()).isTrue();
        assertThat(atThree.cases()).isEmpty();
    }

    // Scenario: A k the run did not measure (and a strategy it did not use, or either left out)
    @Test
    void aStrategyOrKTheRunDidNotUseIsRefusedNamingTheField() {
        assertThatThrownBy(() -> results.getCaseResults(run, "naive", 4, false)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 400).hasMessageStartingWith("k:");
        assertThatThrownBy(() -> results.getCaseResults(run, "hybrid", 3, false)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 400).hasMessageStartingWith("strategy:");
        assertThatThrownBy(() -> results.getCaseResults(run, null, 3, false)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 400).hasMessageStartingWith("strategy:");
        assertThatThrownBy(() -> results.getCaseResults(run, "naive", null, false)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 400).hasMessageStartingWith("k:");
    }

    // Scenario: A running run (and a failed or unknown one)
    @Test
    void aRunningFailedOrUnknownRunHasNoResults() {
        jdbcTemplate.update("DELETE FROM eval_run WHERE status = 'RUNNING'");
        UUID running = insertRun("RUNNING");
        UUID failed = insertRun("FAILED");

        assertThatThrownBy(() -> results.getCaseResults(running, "naive", 3, false)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 409);
        assertThatThrownBy(() -> results.getCaseResults(failed, "naive", 3, false)).isInstanceOf(BizException.class)
                .hasFieldOrPropertyWithValue("code", 409);
        assertThatThrownBy(() -> results.getCaseResults(UUID.randomUUID(), "naive", 3, false))
                .isInstanceOf(BizException.class).hasFieldOrPropertyWithValue("code", 404);
    }

    private static ChunkRefVO ref(UUID chunk, String title) {
        return new ChunkRefVO(chunk.toString(), title, "deposits.md", "release-a · policies");
    }

    private UUID insertChunk(UUID kb, UUID document, String title) {
        return jdbcTemplate.queryForObject("INSERT INTO chunk_bge_m3 (kb_id, doc_id, title, content) "
                + "VALUES (?, ?, ?, 'text') RETURNING id", UUID.class, kb, document, title);
    }

    private UUID insertRun(String status) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, reason, cases_total,
                                      cases_done, finished_at)
                VALUES (?, '["naive"]', '[1, 3]', '{}', ?, ?, 3, 3, CASE WHEN ? = 'RUNNING' THEN NULL ELSE now() END)
                RETURNING id""", UUID.class, dataset, status, "FAILED".equals(status) ? "Case Q-1: down" : null,
                status);
    }

    private UUID insertCase(String externalId, String type) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, ?, ?, ?, 2, 'DEV', 'ALIGNED', 'BENCHMARK') RETURNING id""", UUID.class,
                dataset, externalId, "q " + externalId, type);
    }

    private void storeResult(UUID evalCase, List<UUID> ranked, List<UUID> relevant, String metrics) {
        jdbcTemplate.update("""
                INSERT INTO eval_result (run_id, case_id, strategy, retrieved, relevant, metrics)
                VALUES (?, ?, 'naive', ?::jsonb, ?::jsonb, ?::jsonb)""", run, evalCase, json(ranked), json(relevant),
                metrics);
    }

    /** An agent's run of a case with 2 model calls, 3 tool calls and 812 characters of tool results. */
    private void agentCase(String externalId, UUID session, String outcome, String reason, Integer maxPrompt,
                           Integer tokens, String returned, String expected, String sections, String records) {
        jdbcTemplate.update("""
                INSERT INTO eval_agent_case (run_id, case_id, session_id, outcome, reason, model_calls, tool_calls,
                                             max_prompt_tokens, total_tokens, tool_result_chars, records_returned,
                                             records_relevant, section_metrics, record_metrics)
                SELECT ?, id, ?, ?, ?, 2, 3, ?, ?, 812, ?::jsonb, ?::jsonb, ?::jsonb, ?::jsonb
                FROM eval_case WHERE dataset_id = ? AND external_id = ?""", run, session, outcome, reason, maxPrompt,
                tokens, returned, expected, sections, records, dataset, externalId);
    }

    private static String json(List<UUID> ids) {
        return ids.stream().map(id -> "\"" + id + "\"").toList().toString();
    }
}
