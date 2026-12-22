package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.AgentCaseOutcome;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalRunReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticFiguresVO;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticQuestionTypeVO;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.KReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.MeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.OutcomeCountVO;
import com.thinkxecai.model.vo.EvalRunReportVO.QuestionTypeMeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.SetMeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.SetSpreadVO;
import com.thinkxecai.model.vo.EvalRunVO.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The report from stored results (spec evaluation, ADR 079). Runs and results are written here directly, with chosen
 * metric values, so every mean is known; each test is rolled back.
 */
class EvalReportServiceTest extends ServiceTestSupport {

    @Autowired
    private EvalReportService service;

    private UUID dataset;

    @BeforeEach
    void dataset() {
        jdbcTemplate.update("DELETE FROM eval_run");
        dataset = jdbcTemplate.queryForObject(
                "INSERT INTO eval_dataset (name, source) VALUES ('report', 'MANUAL') RETURNING id", UUID.class);
    }

    // Scenario: The report by question type (means over measured cases only; types without cases left out)
    @Test
    void meansAreOverTheMeasuredCasesOverallAndByQuestionType() {
        UUID run = run("COMPLETED", "[\"naive\"]", "[3, 1]");
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), "naive", metrics(1, 0, 0, 0, 0, 3, 1, 0.5, 1, 1));
        result(run, insertCase("Q-2", QuestionType.MULTI_HOP), "naive", metrics(1, 1, 1, 1, 1, 3, 0.5, 0.25, 0.5, 0.5));
        result(run, insertCase("Q-3", QuestionType.MULTI_HOP), "naive", null);

        EvalRunReportVO report = service.getReport(run);

        assertThat(report.runId()).isEqualTo(run.toString());
        assertThat(report.status()).isEqualTo(Status.COMPLETED);
        assertThat(report.strategies()).singleElement().satisfies(strategy -> {
            assertThat(strategy.strategy()).isEqualTo("naive");
            assertThat(strategy.byK()).extracting(KReportVO::k).containsExactly(1, 3);
            KReportVO atOne = strategy.byK().get(0);
            assertThat(atOne.overall()).isEqualTo(new MeansVO(2, 1, means(0.5, 0.5, 0.5, 0.5), null));
            assertThat(atOne.byQuestionType()).containsExactly(
                    new QuestionTypeMeansVO(QuestionType.SIMPLE_RETRIEVAL, 1, 0, means(0, 0, 0, 0), null),
                    new QuestionTypeMeansVO(QuestionType.MULTI_HOP, 1, 1, means(1, 1, 1, 1), null));
            KReportVO atThree = strategy.byK().get(1);
            assertThat(atThree.overall()).isEqualTo(new MeansVO(2, 1, means(0.75, 0.375, 0.75, 0.75), null));
        });
        assertThat(report.strategies().get(0).byK().get(0).overall().metrics().keySet())
                .containsExactly("recall", "precision", "mrr", "ndcg");
    }

    @Test
    void aQuestionTypeWithOnlyUnmeasuredCasesHasNoMeans() {
        UUID run = run("COMPLETED", "[\"naive\"]", "[1]");
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), "naive", metrics(1, 1, 1, 1, 1));
        result(run, insertCase("Q-2", QuestionType.TEMPORAL_VERSIONED), "naive", null);

        KReportVO atOne = service.getReport(run).strategies().get(0).byK().get(0);

        assertThat(atOne.byQuestionType().get(1)).isEqualTo(new QuestionTypeMeansVO(QuestionType.TEMPORAL_VERSIONED,
                0, 1, null, null));
    }

    @Test
    void eachMeanIsRoundedOnceAtTheEnd() {
        UUID run = run("COMPLETED", "[\"naive\"]", "[1]");
        // Rounded first, 0.00005 and 0.00004 would be 0.0001 and 0, and their mean 0.0001; their mean is 0.000045.
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), "naive", metrics(1, 0.00005, 0, 0, 0));
        result(run, insertCase("Q-2", QuestionType.SIMPLE_RETRIEVAL), "naive", metrics(1, 0.00004, 0, 0, 0));
        // Half-up at the fourth decimal.
        result(run, insertCase("Q-3", QuestionType.MULTI_HOP), "naive", metrics(1, 0.12345, 0.33333, 2.0 / 3, 0));

        KReportVO atOne = service.getReport(run).strategies().get(0).byK().get(0);

        assertThat(atOne.byQuestionType().get(0).metrics()).containsEntry("recall", 0.0);
        assertThat(atOne.byQuestionType().get(1).metrics()).isEqualTo(means(0.1235, 0.3333, 0.6667, 0));
    }

    // Metric names come from the stored results: one no bean gives today follows the beans' metrics.
    @Test
    void aStoredMetricNoBeanGivesIsListedAfterTheOthers() {
        UUID run = run("COMPLETED", "[\"naive\"]", "[1]");
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), "naive",
                "{\"1\": {\"hits\": 1, \"ndcg\": 1, \"mrr\": 1, \"precision\": 1, \"recall\": 1}}");
        result(run, insertCase("Q-2", QuestionType.SIMPLE_RETRIEVAL), "naive",
                "{\"1\": {\"hits\": 0, \"ndcg\": 0, \"mrr\": 0, \"precision\": 0, \"recall\": 0}}");

        Map<String, Double> overall = service.getReport(run).strategies().get(0).byK().get(0).overall().metrics();

        assertThat(overall.keySet()).containsExactly("recall", "precision", "mrr", "ndcg", "hits");
        assertThat(overall).containsEntry("hits", 0.5);
    }

    // A measured result without a metric another one has is not averaged as 0.
    @Test
    void aMeasuredResultMissingAMetricIsRefused() {
        UUID run = run("COMPLETED", "[\"naive\"]", "[1]");
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), "naive", metrics(1, 1, 1, 1, 1));
        result(run, insertCase("Q-2", QuestionType.SIMPLE_RETRIEVAL), "naive",
                "{\"1\": {\"mrr\": 0, \"precision\": 0, \"recall\": 0}}");

        assertThatThrownBy(() -> service.getReport(run))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("A stored result of case Q-2 has no ndcg at k 1");
    }

    @Test
    void strategiesKeepTheRunsOrder() {
        UUID run = run("COMPLETED", "[\"naive\", \"other\"]", "[1]");
        UUID kase = insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL);
        result(run, kase, "naive", metrics(1, 1, 1, 1, 1));
        result(run, kase, "other", metrics(1, 0, 0, 0, 0));

        EvalRunReportVO report = service.getReport(run);

        assertThat(report.strategies()).extracting(EvalRunReportVO.StrategyReportVO::strategy)
                .containsExactly("naive", "other");
        assertThat(report.strategies().get(1).byK().get(0).overall().metrics()).isEqualTo(means(0, 0, 0, 0));
    }

    // Scenario: An Agentic report (and by question type)
    @Test
    void anAgenticReportCountsFailedCasesAndLeavesThemOutOfItsMeans() {
        UUID run = agenticRun();
        UUID first = insertCase("Q-1", QuestionType.MULTI_HOP);
        agentCase(run, first, "ANSWERED", 2, 3, 1000, 1500, 400, "0.5, 1.0", "1.0, 0.25");
        // The same case in another run is not this run's.
        agentCase(agenticRun(), first, "MAX_STEPS", 20, 20, 5000, 9000, 7000, "1.0, 1.0", "1.0, 1.0");
        agentCase(run, insertCase("Q-2", QuestionType.MULTI_HOP), "ASKED_USER", 1, 1, null, null, 101, null, "0.0, 0.0");
        agentCase(run, insertCase("Q-3", QuestionType.SIMPLE_RETRIEVAL), "ANSWERED", 2, 0, 2001, 2500, 0,
                "0.16666, 0.33333", "0.0, 0.0");
        agentCase(run, insertCase("Q-4", QuestionType.TEMPORAL_VERSIONED), "FAILED", 9, 9, 9000, 9000, 9000, null, null);

        AgenticReportVO agentic = service.getReport(run).agentic();

        assertThat(agentic.overall()).isEqualTo(new AgenticFiguresVO(4, 1, outcomes(2, 1), 1.6667, 1.3333, 1500.5,
                2000.0, 167.0, new SetMeansVO(2, 0.3333, 0.6667), new SetMeansVO(3, 0.3333, 0.0833), null));
        assertThat(agentic.byQuestionType()).containsExactly(
                new AgenticQuestionTypeVO(QuestionType.SIMPLE_RETRIEVAL, new AgenticFiguresVO(1, 0, outcomes(1, 0), 2.0,
                        0.0, 2001.0, 2500.0, 0.0, new SetMeansVO(1, 0.1667, 0.3333), new SetMeansVO(1, 0.0, 0.0), null)),
                new AgenticQuestionTypeVO(QuestionType.MULTI_HOP, new AgenticFiguresVO(2, 0, outcomes(1, 1), 1.5, 2.0,
                        1000.0, 1500.0, 250.5, new SetMeansVO(1, 0.5, 1.0), new SetMeansVO(2, 0.5, 0.125), null)),
                new AgenticQuestionTypeVO(QuestionType.TEMPORAL_VERSIONED, new AgenticFiguresVO(1, 1, outcomes(0, 0),
                        null, null, null, null, null, new SetMeansVO(0, null, null), new SetMeansVO(0, null, null), null)));
    }

    // Scenario: Two repeats by hand (agent runs, ADR 100)
    @Test
    void anAgentRunsMeansAreOverItsRepeatsWithTheirSpread() {
        UUID run = agenticRun();
        UUID first = insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL);
        UUID second = insertCase("Q-2", QuestionType.SIMPLE_RETRIEVAL);
        // Repeat 1: recall 0.2 and 0.6, a mean of 0.4; repeat 2: 0.6 and 0.6, a mean of 0.6.
        result(run, first, 1, "agentic", metrics(3, 0.2, 0, 0, 0));
        result(run, second, 1, "agentic", metrics(3, 0.6, 0, 0, 0));
        result(run, first, 2, "agentic", metrics(3, 0.6, 0, 0, 0));
        result(run, second, 2, "agentic", metrics(3, 0.6, 0, 0, 0));

        MeansVO overall = service.getReport(run).strategies().get(0).byK().get(0).overall();

        assertThat(overall.measured()).isEqualTo(4);
        assertThat(overall.metrics()).containsEntry("recall", 0.5);
        assertThat(overall.sd()).containsEntry("recall", 0.1414).containsEntry("precision", 0.0);
    }

    // Scenario: One repeat (agent runs, ADR 100)
    @Test
    void oneRepeatHasMeansAndNoSpread() {
        UUID run = agenticRun();
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), 1, "agentic", metrics(3, 0.2, 0, 0, 0));
        agentCase(run, insertCase("Q-2", QuestionType.SIMPLE_RETRIEVAL), 1, "ANSWERED", 2, 1, 10, 20, 5, null, null);

        EvalRunReportVO report = service.getReport(run);

        assertThat(report.strategies().get(0).byK().get(0).overall().sd()).isNull();
        assertThat(report.agentic().overall().modelCalls()).isEqualTo(2.0);
        assertThat(report.agentic().overall().sd()).isNull();
    }

    // Failed cases are counted per repeat and left out of that repeat's means.
    @Test
    void anAgentRunsFiguresAreTheMeansOfItsRepeatsAndCountEveryRepeat() {
        UUID run = agenticRun();
        UUID first = insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL);
        UUID second = insertCase("Q-2", QuestionType.SIMPLE_RETRIEVAL);
        // Repeat 1: 2 and 4 model calls, a mean of 3; repeat 2: 6 and a failed case, a mean of 6.
        agentCase(run, first, 1, "ANSWERED", 2, 0, null, null, 0, "1.0, 1.0", null);
        agentCase(run, second, 1, "ANSWERED", 4, 2, null, null, 0, "0.0, 0.0", null);
        agentCase(run, first, 2, "ASKED_USER", 6, 1, null, null, 0, "0.5, 0.5", null);
        agentCase(run, second, 2, "FAILED", 9, 9, null, null, 0, null, null);

        AgenticFiguresVO overall = service.getReport(run).agentic().overall();

        assertThat(overall.cases()).isEqualTo(4);
        assertThat(overall.failed()).isEqualTo(1);
        assertThat(overall.outcomes()).isEqualTo(outcomes(2, 1));
        assertThat(overall.modelCalls()).isEqualTo(4.5);
        assertThat(overall.sd().modelCalls()).isEqualTo(2.1213);
        assertThat(overall.sections()).isEqualTo(new SetMeansVO(3, 0.5, 0.5));
        assertThat(overall.sd().sections().recall()).isEqualTo(0.0);
        assertThat(overall.sd().totalTokens()).isNull();
        assertThat(overall.sd().records()).isEqualTo(new SetSpreadVO(null, null));
    }

    @Test
    void aRetrievalRunHasNoAgenticPart() {
        assertThat(service.getReport(run("COMPLETED", "[\"naive\"]", "[1]")).agentic()).isNull();
    }

    // A report does not change when the knowledge bases do (its stored half: the case's evidence changing)
    @Test
    void theReportReadsOnlyTheStoredResults() {
        UUID run = run("COMPLETED", "[\"naive\"]", "[1]");
        UUID kase = insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL);
        result(run, kase, "naive", metrics(1, 1, 1, 1, 1));
        EvalRunReportVO before = service.getReport(run);

        jdbcTemplate.update("UPDATE eval_case SET expected_evidence = '{\"documents\": [], \"records\": [\"r\"]}', "
                + "question_type = 'MULTI_HOP' WHERE id = ?", kase);
        jdbcTemplate.update("UPDATE eval_result SET relevant = '[]', retrieved = '[]' WHERE run_id = ?", run);

        assertThat(service.getReport(run).strategies().get(0).byK().get(0).overall())
                .isEqualTo(before.strategies().get(0).byK().get(0).overall());
    }

    @Test
    void aStoppedRunHasAReportSayingSo() {
        UUID run = run("STOPPED", "[\"naive\"]", "[1]");
        result(run, insertCase("Q-1", QuestionType.SIMPLE_RETRIEVAL), "naive", metrics(1, 1, 1, 1, 1));

        EvalRunReportVO report = service.getReport(run);

        assertThat(report.status()).isEqualTo(Status.STOPPED);
        assertThat(report.strategies().get(0).byK().get(0).overall().measured()).isEqualTo(1);
    }

    @Test
    void aRunningOrFailedRunHasNoReport() {
        UUID running = run("RUNNING", "[\"naive\"]", "[1]");
        assertThatThrownBy(() -> service.getReport(running))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessageContaining("still running");
        jdbcTemplate.update("DELETE FROM eval_run WHERE id = ?", running);
        UUID failedRun = jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, reason, cases_total,
                                      finished_at)
                VALUES (?, '["naive"]', '[1]', '{}', 'FAILED', 'Case Q-1: boom', 3, now()) RETURNING id""",
                UUID.class, dataset);

        assertThatThrownBy(() -> service.getReport(failedRun))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409))
                .hasMessage("The run failed, so it has no report: Case Q-1: boom");
    }

    @Test
    void anUnknownRunIsNotFound() {
        assertThatThrownBy(() -> service.getReport(UUID.randomUUID()))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    private UUID run(String status, String strategies, String kValues) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, strategies, k_values, filters, status, cases_total, finished_at)
                VALUES (?, ?::jsonb, ?::jsonb, '{}', ?, 3, CASE WHEN ? = 'RUNNING' THEN NULL ELSE now() END)
                RETURNING id""", UUID.class, dataset, strategies, kValues, status, status);
    }

    private UUID agenticRun() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status, cases_total,
                                      finished_at)
                VALUES (?, 'AGENT', gen_random_uuid(), '{}', '["agentic"]', '[3]', '{}', 'COMPLETED', 4, now())
                RETURNING id""", UUID.class, dataset);
    }

    /** Sections and records as "recall, precision"; null when not measured. */
    private void agentCase(UUID run, UUID kase, String outcome, int modelCalls, int toolCalls, Integer maxPrompt,
                           Integer tokens, int characters, String sections, String records) {
        agentCase(run, kase, 1, outcome, modelCalls, toolCalls, maxPrompt, tokens, characters, sections, records);
    }

    private void agentCase(UUID run, UUID kase, int repeat, String outcome, int modelCalls, int toolCalls,
                           Integer maxPrompt, Integer tokens, int characters, String sections, String records) {
        jdbcTemplate.update("""
                INSERT INTO eval_agent_case (run_id, case_id, repeat, outcome, reason, model_calls, tool_calls,
                                             max_prompt_tokens, total_tokens, tool_result_chars, records_returned,
                                             records_relevant, section_metrics, record_metrics)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, '[]', '[]', ?::jsonb, ?::jsonb)""", run, kase, repeat, outcome,
                "FAILED".equals(outcome) ? "down" : null, modelCalls, toolCalls, maxPrompt, tokens, characters,
                scores(sections), scores(records));
    }

    private static String scores(String recallAndPrecision) {
        return recallAndPrecision == null ? null
                : "{\"recall\": " + recallAndPrecision.replace(", ", ", \"precision\": ") + "}";
    }

    private static List<OutcomeCountVO> outcomes(int answered, int askedUser) {
        return List.of(new OutcomeCountVO(AgentCaseOutcome.ANSWERED, answered),
                new OutcomeCountVO(AgentCaseOutcome.TERMINATED, 0),
                new OutcomeCountVO(AgentCaseOutcome.ASKED_USER, askedUser),
                new OutcomeCountVO(AgentCaseOutcome.MAX_STEPS, 0), new OutcomeCountVO(AgentCaseOutcome.MODEL_CALLS, 0));
    }

    private UUID insertCase(String externalId, QuestionType type) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source)
                VALUES (?, ?, 'q', ?, 1, 'DEV', 'ALIGNED', 'MANUAL') RETURNING id""",
                UUID.class, dataset, externalId, type.name());
    }

    private void result(UUID run, UUID kase, String strategy, String metrics) {
        result(run, kase, 1, strategy, metrics);
    }

    private void result(UUID run, UUID kase, int repeat, String strategy, String metrics) {
        jdbcTemplate.update("""
                INSERT INTO eval_result (run_id, case_id, repeat, strategy, retrieved, relevant, metrics)
                VALUES (?, ?, ?, ?, '[]', '[]', ?::jsonb)""", run, kase, repeat, strategy, metrics);
    }

    /** Stored metrics: groups of k, recall, precision, mrr, ndcg. */
    private static String metrics(double... groups) {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < groups.length; i += 5) {
            json.append(i == 0 ? "" : ", ").append('"').append((int) groups[i]).append("\": {")
                    .append("\"ndcg\": ").append(groups[i + 4]).append(", \"mrr\": ").append(groups[i + 3])
                    .append(", \"precision\": ").append(groups[i + 2]).append(", \"recall\": ").append(groups[i + 1])
                    .append('}');
        }
        return json.append('}').toString();
    }

    private static Map<String, Double> means(double recall, double precision, double mrr, double ndcg) {
        Map<String, Double> means = new LinkedHashMap<>();
        means.put("recall", recall);
        means.put("precision", precision);
        means.put("mrr", mrr);
        means.put("ndcg", ndcg);
        return means;
    }
}
