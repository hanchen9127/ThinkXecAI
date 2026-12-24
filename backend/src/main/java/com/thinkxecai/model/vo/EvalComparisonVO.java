package com.thinkxecai.model.vo;

import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticFiguresVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.FiguresVO;

import java.util.List;

/**
 * Two or three completed scorings of one dataset side by side (ADR 101), each over the cases all of them scored: a
 * case that failed in one run is in none of the figures.
 *
 * @param sharedCases the cases every scoring scored
 * @param scorings    in the order they were named
 */
public record EvalComparisonVO(String datasetId, int sharedCases, List<ComparedScoringVO> scorings) {

    /**
     * One scoring, with its run's agent as it was when the run was accepted, and its figures over the shared cases:
     * over all of them, for each question type that has some, in the enum's order, and for each difficulty that has
     * some, from 1 to 5.
     */
    public record ComparedScoringVO(String scoringId, String runId, String agentName, String ragMode, String model,
                                    ComparedFiguresVO overall, List<QuestionTypeVO> byQuestionType,
                                    List<DifficultyVO> byDifficulty) {
    }

    /** {@link ComparedFiguresVO} for the shared cases of one question type. */
    public record QuestionTypeVO(QuestionType questionType, ComparedFiguresVO figures) {
    }

    /** {@link ComparedFiguresVO} for the shared cases of one difficulty. */
    public record DifficultyVO(int difficulty, ComparedFiguresVO figures) {
    }

    /**
     * @param run     retrieval (sections and records) and cost, as the run's report gives them
     * @param answers the answers and the trajectory, as the scoring's report gives them; the trajectory is null for a
     *                Naive or Hybrid run
     */
    public record ComparedFiguresVO(AgenticFiguresVO run, FiguresVO answers) {
    }

}
