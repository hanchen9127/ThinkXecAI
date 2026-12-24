package com.thinkxecai.service;

import com.thinkxecai.exception.BizException;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalComparisonVO;
import com.thinkxecai.model.vo.EvalComparisonVO.ComparedScoringVO;
import com.thinkxecai.model.vo.EvalComparisonVO.DifficultyVO;
import com.thinkxecai.model.vo.EvalComparisonVO.QuestionTypeVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Comparing scorings (spec evaluation, ADR 101) from rows written here: one dataset of three cases, Q-1 (multi-hop,
 * difficulty 2), Q-2 (simple retrieval, difficulty 4) and Q-3 (multi-hop, difficulty 4); a Naive, a Hybrid and an
 * Agentic run of all three, with a completed scoring each. Q-3 failed in the Agentic run, so that scoring has no score
 * for it and Q-1 and Q-2 are the shared cases.
 */
class EvalComparisonServiceTest extends ServiceTestSupport {

    @Autowired
    private EvalComparisonService service;

    @Autowired
    private EvalScoringFacadeService scorings;

    private UUID agent;
    private UUID dataset;
    private UUID q1;
    private UUID q2;
    private UUID q3;
    private UUID naiveRun;
    private UUID naive;
    private UUID hybrid;
    private UUID agentic;

    @BeforeEach
    void threeScoringsOfOneDataset() {
        agent = insertAgent("comparison-agent");
        dataset = insertDataset("comparison");
        q1 = insertCase(dataset, "Q-1", "MULTI_HOP", 2);
        q2 = insertCase(dataset, "Q-2", "SIMPLE_RETRIEVAL", 4);
        q3 = insertCase(dataset, "Q-3", "MULTI_HOP", 4);
        naiveRun = insertRun(dataset, "NAIVE", "Support, Naive");
        UUID hybridRun = insertRun(dataset, "HYBRID", "Support, Hybrid");
        UUID agenticRun = insertRun(dataset, "AGENTIC", "Support, Agentic");
        for (UUID evalCase : List.of(q1, q2, q3)) {
            insertAgentCase(naiveRun, evalCase, "ANSWERED", 1);
            insertAgentCase(hybridRun, evalCase, "ANSWERED", 1);
        }
        insertAgentCase(agenticRun, q1, "ANSWERED", 4);
        insertAgentCase(agenticRun, q2, "ANSWERED", 6);
        insertAgentCase(agenticRun, q3, "FAILED", 100);
        naive = insertScoring(naiveRun, "COMPLETED");
        hybrid = insertScoring(hybridRun, "COMPLETED");
        agentic = insertScoring(agenticRun, "COMPLETED");
        for (UUID evalCase : List.of(q1, q2, q3)) {
            insertScore(naive, evalCase, false, evalCase.equals(q1));
            insertScore(hybrid, evalCase, false, true);
        }
        insertScore(agentic, q1, true, true);
        insertScore(agentic, q2, true, false);
    }

    // Scenarios: Three scorings with one case not shared; The figures of the shared cases; Naive beside Agentic;
    // By difficulty
    @Test
    void threeScoringsAreComparedOnTheCasesAllOfThemScored() {
        EvalComparisonVO comparison = service.compare(List.of(naive, hybrid, agentic));

        assertThat(comparison.datasetId()).isEqualTo(dataset.toString());
        assertThat(comparison.sharedCases()).isEqualTo(2);
        assertThat(comparison.scorings()).extracting(ComparedScoringVO::scoringId, ComparedScoringVO::agentName,
                ComparedScoringVO::ragMode, ComparedScoringVO::model).containsExactly(
                tuple(naive.toString(), "Support, Naive", "NAIVE", "deepseek-flash"),
                tuple(hybrid.toString(), "Support, Hybrid", "HYBRID", "deepseek-flash"),
                tuple(agentic.toString(), "Support, Agentic", "AGENTIC", "deepseek-flash"));
        assertThat(comparison.scorings().get(0).runId()).isEqualTo(naiveRun.toString());

        ComparedScoringVO naiveScoring = comparison.scorings().get(0);
        assertThat(naiveScoring.overall().answers().cases()).as("Q-3 left out").isEqualTo(2);
        assertThat(naiveScoring.overall().answers().passed()).as("only Q-1 passes").isEqualTo(1);
        assertThat(naiveScoring.overall().run().cases()).isEqualTo(2);
        assertThat(scorings.getReport(naive).overall().cases()).as("the scoring's own report keeps Q-3")
                .isEqualTo(3);

        ComparedScoringVO agenticScoring = comparison.scorings().get(2);
        assertThat(agenticScoring.overall().run().failed()).as("the failed case is not shared").isZero();
        assertThat(agenticScoring.overall().run().modelCalls()).as("(4 + 6) / 2, not the failed case's 100")
                .isEqualTo(5.0);
        assertThat(agenticScoring.overall().answers().toolsUsed()).isEqualTo(0.5);
        assertThat(naiveScoring.overall().answers().toolsUsed()).as("not measured for Naive").isNull();
        assertThat(naiveScoring.overall().answers().steps()).isNull();
        assertThat(naiveScoring.overall().answers().callsWasted()).isNull();

        assertThat(agenticScoring.byQuestionType()).extracting(QuestionTypeVO::questionType,
                type -> type.figures().answers().cases()).containsExactly(
                tuple(QuestionType.SIMPLE_RETRIEVAL, 1), tuple(QuestionType.MULTI_HOP, 1));
        assertThat(agenticScoring.byDifficulty()).extracting(DifficultyVO::difficulty,
                difficulty -> difficulty.figures().answers().cases(),
                difficulty -> difficulty.figures().run().modelCalls())
                .containsExactly(tuple(2, 1, 4.0), tuple(4, 1, 6.0));
    }

    // Scenarios: Scorings of two datasets; A scoring still running
    @Test
    void aComparisonThatCannotBeMadeIsRefused() {
        // Each refusal below would otherwise be a comparison that can be made, so only its own check refuses it.
        UUID secondOfNaiveRun = insertScoring(naiveRun, "COMPLETED");
        insertScore(secondOfNaiveRun, q1, false, true);
        insertScore(secondOfNaiveRun, q2, false, true);
        UUID fourthRun = insertRun(dataset, "HYBRID", "Fourth");
        insertAgentCase(fourthRun, q1, "ANSWERED", 1);
        UUID fourth = insertScoring(fourthRun, "COMPLETED");
        insertScore(fourth, q1, false, true);
        UUID otherDataset = insertDataset("comparison-other");
        UUID otherRun = insertRun(otherDataset, "NAIVE", "Other");
        UUID other = insertScoring(otherRun, "COMPLETED");
        insertScore(other, insertCase(otherDataset, "Q-1", "MULTI_HOP", 2), false, true);
        UUID emptyRun = insertRun(dataset, "NAIVE", "Empty");
        UUID empty = insertScoring(emptyRun, "COMPLETED");
        UUID running = insertScoring(insertRun(dataset, "HYBRID", "Running"), "RUNNING");

        List<Map.Entry<List<UUID>, String>> refusals = List.of(
                Map.entry(List.of(naive), "Compare two or three scorings."),
                Map.entry(List.of(naive, hybrid, agentic, fourth), "Compare two or three scorings."),
                Map.entry(List.of(naive, naive), "A scoring is named twice; compare different scorings."),
                Map.entry(List.of(naive, secondOfNaiveRun),
                        "Two scorings are of one run; compare scorings of different runs."),
                Map.entry(List.of(naive, other),
                        "The scorings are of runs on different datasets; compare one dataset's."),
                Map.entry(List.of(naive, empty), "The scorings share no scored case."));
        for (Map.Entry<List<UUID>, String> refusal : refusals) {
            assertThatThrownBy(() -> service.compare(refusal.getKey())).as(refusal.getValue())
                    .isInstanceOfSatisfying(BizException.class, e -> {
                        assertThat(e.getCode()).isEqualTo(400);
                        assertThat(e.getMessage()).isEqualTo(refusal.getValue());
                    });
        }
        assertThat(service.compare(List.of(naive, fourth)).sharedCases()).as("the fourth alone is comparable")
                .isEqualTo(1);
        assertThatThrownBy(() -> service.compare(null))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400));
        assertThatThrownBy(() -> service.compare(List.of(naive, running)))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        assertThatThrownBy(() -> service.compare(List.of(naive, UUID.randomUUID())))
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    private UUID insertDataset(String name) {
        return jdbcTemplate.queryForObject("INSERT INTO eval_dataset (name, source, release_id) "
                + "VALUES (?, 'MANUAL', ?) RETURNING id", UUID.class, name, name + "-release");
    }

    private UUID insertCase(UUID datasetId, String externalId, String questionType, int difficulty) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_case (dataset_id, external_id, question, question_type, difficulty, split,
                                       alignment_status, source, required_assertions, negative_assertions)
                VALUES (?, ?, ?, ?, ?, 'TEST', 'ALIGNED', 'MANUAL', '["The refund was declined"]', '[]')
                RETURNING id""", UUID.class, datasetId, externalId, "Question " + externalId, questionType,
                difficulty);
    }

    private UUID insertRun(UUID datasetId, String ragMode, String name) {
        String agentJson = "{\"id\": \"" + agent + "\", \"name\": \"" + name + "\", \"ragMode\": \"" + ragMode
                + "\", \"model\": \"deepseek-flash\", \"toolPacks\": []}";
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_run (dataset_id, kind, agent_id, agent, strategies, k_values, filters, status,
                                      cases_total, finished_at)
                VALUES (?, 'AGENT', ?, ?::jsonb, ?::jsonb, '[3, 5, 10]', '{}', 'COMPLETED', 3, now())
                RETURNING id""", UUID.class, datasetId, agent, agentJson,
                "[\"" + ragMode.toLowerCase(Locale.ROOT) + "\"]");
    }

    private void insertAgentCase(UUID run, UUID evalCase, String outcome, int modelCalls) {
        jdbcTemplate.update("""
                INSERT INTO eval_agent_case (run_id, case_id, outcome, reason, model_calls, tool_calls,
                                             tool_result_chars, records_returned, records_relevant)
                VALUES (?, ?, ?, ?, ?, 1, 10, '[]', '[]')""", run, evalCase, outcome,
                outcome.equals("FAILED") ? "The model failed." : null, modelCalls);
    }

    private UUID insertScoring(UUID run, String status) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO eval_scoring (run_id, status, cases_total, finished_at)
                VALUES (?, ?, 3, CASE WHEN ? = 'RUNNING' THEN NULL ELSE now() END) RETURNING id""", UUID.class,
                run, status, status);
    }

    /** An answered, judged case with one required statement that {@code holds}; Agentic ones used one tool of two. */
    private void insertScore(UUID scoring, UUID evalCase, boolean trajectory, boolean holds) {
        jdbcTemplate.update("""
                INSERT INTO eval_answer_score (scoring_id, case_id, answered, judged_by, claims, faithfulness,
                                               relevancy, tools_used, steps, calls_wasted)
                VALUES (?, ?, true, 'judge', '[]', '{"counted": 1, "total": 1}', '{"counted": 1, "total": 1}',
                        ?::jsonb, ?::jsonb, ?::jsonb)""", scoring, evalCase,
                trajectory ? "{\"counted\": 1, \"total\": 2}" : null,
                trajectory ? "{\"completed\": 1, \"total\": 2, \"concludes\": true}" : null,
                trajectory ? "{\"counted\": 0, \"total\": 1}" : null);
        jdbcTemplate.update("""
                INSERT INTO eval_verdict (scoring_id, case_id, kind, position, judge_verdict, judge_reason, overlap,
                                          verdict, reason, decided_by)
                VALUES (?, ?, 'REQUIRED', 0, ?, 'as stated', ?, ?, 'as stated', 'judge')""", scoring, evalCase,
                holds, holds, holds);
    }

}
