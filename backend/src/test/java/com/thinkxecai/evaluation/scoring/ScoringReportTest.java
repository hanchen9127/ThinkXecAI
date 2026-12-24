package com.thinkxecai.evaluation.scoring;

import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.FiguresVO;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A scoring's figures from its cases (spec evaluation, ADR 099), computed by hand. */
class ScoringReportTest {

    private static final Count NONE = new Count(0, 0);
    private static final Trajectory.Steps SEARCH_THEN_CONCLUDE = new Trajectory.Steps(1, 2, true);

    // Scenario: Waiting cases are in no mean
    @Test
    void aCaseWhosePassWaitsIsCountedApartAndInNoMeanOfWhatItWaitsFor() {
        FiguresVO figures = ScoringReport.figures(List.of(
                answered("Q-1", true, new Count(1, 1)),
                answered("Q-2", true, new Count(1, 2)),
                answered("Q-3", false, new Count(0, 1)),
                answered("Q-4", null, null)));

        assertThat(figures.cases()).isEqualTo(4);
        assertThat(figures.answered()).isEqualTo(4);
        assertThat(figures.judged()).isEqualTo(3);
        assertThat(figures.passed()).isEqualTo(2);
        assertThat(figures.waiting()).isEqualTo(1);
        assertThat(figures.passRate()).isEqualTo(0.6667);
        assertThat(figures.faithfulness()).as("(1 + 0.5 + 0) / 3").isEqualTo(0.5);
        assertThat(figures.steps()).as("Q-1 and Q-2 conclude, Q-3 does not, Q-4 waits: (1 + 1 + 0.5) / 3")
                .isEqualTo(0.8333);
    }

    // Scenario: The pass rate over all cases
    @Test
    void thePassRateIsOverTheJudgedCasesAndOverAllOfThem() {
        FiguresVO figures = ScoringReport.figures(List.of(
                answered("Q-1", true, new Count(1, 1)),
                answered("Q-2", true, new Count(1, 1)),
                answered("Q-3", false, new Count(1, 1)),
                noAnswer("Q-4")));

        assertThat(figures.noAnswer()).isEqualTo(1);
        assertThat(figures.judged()).isEqualTo(3);
        assertThat(figures.passRate()).isEqualTo(0.6667);
        assertThat(figures.passRateAllCases()).isEqualTo(0.5);
        assertThat(figures.toolsUsed()).as("the answered cases' 1 and the unanswered one's 0").isEqualTo(0.75);
        assertThat(figures.steps()).as("Q-3, and Q-4 without an answer, do not conclude: (1 + 1 + 0.5 + 0.5) / 4")
                .isEqualTo(0.75);
    }

    // Scenario: A Naive answer waits for the judge
    @Test
    void aCaseWithoutATrajectoryIsInNoMeanOfOne() {
        ScoredCase agentic = new ScoredCase("Q-1", "MULTI_HOP", true, List.of(true), List.of(), new Count(1, 1),
                null, new Count(1, 2), SEARCH_THEN_CONCLUDE, new Count(1, 4), null, false, 3, null);
        ScoredCase naive = new ScoredCase("Q-2", "MULTI_HOP", true, List.of(true), List.of(), new Count(0, 1), null,
                null, null, null, null, false, 3, null);

        FiguresVO figures = ScoringReport.figures(List.of(agentic, naive));

        assertThat(naive.stepsCount()).isNull();
        assertThat(figures.faithfulness()).as("both cases: (1 + 0) / 2").isEqualTo(0.5);
        assertThat(figures.toolsUsed()).as("Q-1 alone").isEqualTo(0.5);
        assertThat(figures.steps()).as("Q-1 alone, which concludes").isEqualTo(1.0);
        assertThat(figures.callsWasted()).as("Q-1 alone").isEqualTo(0.25);
        assertThat(ScoringReport.figures(List.of(naive)).toolsUsed()).isNull();
    }

    @Test
    void aFailedStatementDecidesTheCaseEvenWhileAnotherWaits() {
        ScoredCase failed = new ScoredCase("Q-1", "MULTI_HOP", true, Arrays.asList(false, null), List.of(false),
                null, null, NONE, SEARCH_THEN_CONCLUDE, NONE, null, true, 3, null);

        assertThat(failed.passes()).isFalse();
        assertThat(failed.undecided()).isFalse();
        assertThat(failed.stepsCount()).isEqualTo(new Count(1, 2));
        assertThat(ScoringReport.figures(List.of(failed)).judged()).isEqualTo(1);
    }

    @Test
    void theSupportCaseShareIsOverTheAnswersItWasMeasuredOn() {
        ScoredCase flagged = new ScoredCase("Q-1", "MULTI_HOP", true, List.of(true), List.of(), null, null, NONE,
                SEARCH_THEN_CONCLUDE, NONE, true, false, 3, null);
        ScoredCase notFlagged = new ScoredCase("Q-2", "MULTI_HOP", true, List.of(true), List.of(), null, null, NONE,
                SEARCH_THEN_CONCLUDE, NONE, false, false, 3, null);
        ScoredCase unmeasured = new ScoredCase("Q-3", "MULTI_HOP", true, List.of(true), List.of(), null, null, NONE,
                SEARCH_THEN_CONCLUDE, NONE, null, false, 3, null);

        ScoredCase unanswered = new ScoredCase("Q-4", "MULTI_HOP", false, List.of(), List.of(), null, null, NONE,
                SEARCH_THEN_CONCLUDE, NONE, false, false, 3, null);

        assertThat(ScoringReport.figures(List.of(flagged, notFlagged, unmeasured, unanswered)).onlySupportCases())
                .as("over the two answers it was measured on").isEqualTo(0.5);
        assertThat(ScoringReport.figures(List.of(unmeasured)).onlySupportCases()).isNull();
        assertThat(ScoringReport.figures(List.of()).passRate()).isNull();
        assertThat(ScoringReport.figures(List.of()).faithfulness()).isNull();
    }

    @Test
    void eachQuestionTypeWithCasesIsGivenInTheEnumsOrder() {
        EvalScoringReportVO report = ScoringReport.of("s", List.of(
                new ScoredCase("Q-1", "MULTI_SOURCE", false, List.of(), List.of(), null, null, NONE,
                        SEARCH_THEN_CONCLUDE, NONE, null, false, 3, null),
                new ScoredCase("Q-2", "SIMPLE_RETRIEVAL", false, List.of(), List.of(), null, null, NONE,
                        SEARCH_THEN_CONCLUDE, NONE, null, false, 3, null),
                new ScoredCase("Q-3", "MULTI_SOURCE", false, List.of(), List.of(), null, null, NONE,
                        SEARCH_THEN_CONCLUDE, NONE, null, false, 3, null)));

        assertThat(report.overall().cases()).isEqualTo(3);
        assertThat(report.byQuestionType()).extracting(EvalScoringReportVO.QuestionTypeFiguresVO::questionType)
                .containsExactly(QuestionType.SIMPLE_RETRIEVAL, QuestionType.MULTI_SOURCE);
        assertThat(report.byQuestionType().get(1).figures().cases()).isEqualTo(2);
    }

    // Scenario: By difficulty (of the scoring's own report)
    @Test
    void eachDifficultyWithCasesIsGivenInOrder() {
        EvalScoringReportVO report = ScoringReport.of("s", List.of(of(4, true, null), of(2, true, null),
                of(4, false, null)));

        assertThat(report.byDifficulty()).extracting(EvalScoringReportVO.DifficultyFiguresVO::difficulty)
                .containsExactly(2, 4);
        assertThat(report.byDifficulty().get(1).figures().cases()).isEqualTo(2);
        assertThat(report.byDifficulty().get(1).figures().passed()).isEqualTo(1);
    }

    @Test
    void wordOverlapsAgreementIsPooledOverTheStatementsOfAnsweredCases() {
        FiguresVO figures = ScoringReport.figures(List.of(of(1, true, new Count(3, 3)), of(1, true, new Count(0, 1)),
                of(1, true, null), new ScoredCase("Q-9", "MULTI_HOP", false, List.of(), List.of(), null, null,
                        null, null, null, null, false, 1, new Count(0, 5))));

        assertThat(figures.overlapAgreement()).as("3 of 4 statements, not the mean of 1 and 0; no answer left out")
                .isEqualTo(0.75);
        assertThat(ScoringReport.figures(List.of(of(1, true, null))).overlapAgreement()).isNull();
    }

    private static ScoredCase of(int difficulty, boolean holds, Count overlap) {
        return new ScoredCase("Q-" + difficulty, "MULTI_HOP", true, List.of(holds), List.of(), null, null, null,
                null, null, null, false, difficulty, overlap);
    }

    /** An answered case with one required statement, all its tools used, and the given faithfulness. */
    private static ScoredCase answered(String externalId, Boolean holds, Count faithfulness) {
        return new ScoredCase(externalId, "MULTI_HOP", true, Arrays.asList(holds), List.of(false), faithfulness,
                new Count(1, 1), new Count(1, 1), SEARCH_THEN_CONCLUDE, NONE, null, holds == null, 3, null);
    }

    private static ScoredCase noAnswer(String externalId) {
        return new ScoredCase(externalId, "MULTI_HOP", false, List.of(), List.of(), null, null, new Count(0, 1),
                SEARCH_THEN_CONCLUDE, NONE, null, false, 3, null);
    }

}
