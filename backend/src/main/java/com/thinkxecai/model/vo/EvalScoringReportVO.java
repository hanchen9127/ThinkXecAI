package com.thinkxecai.model.vo;

import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A completed scoring's figures (ADR 099, ADR 101): over all its cases, for each question type that has cases, in the
 * enum's order, and for each difficulty that has cases, from 1 to 5. Read from the stored verdicts, so a verdict the
 * second judge settles later changes them.
 */
public record EvalScoringReportVO(String scoringId, FiguresVO overall, List<QuestionTypeFiguresVO> byQuestionType,
                                  List<DifficultyFiguresVO> byDifficulty) {

    /** {@link FiguresVO} for the cases of one question type. */
    public record QuestionTypeFiguresVO(QuestionType questionType, FiguresVO figures) {
    }

    /** {@link FiguresVO} for the cases of one difficulty. */
    public record DifficultyFiguresVO(int difficulty, FiguresVO figures) {
    }

    /**
     * Counts, and means to 4 decimals. A case that waits is in no mean of what it waits for; a mean is null when no
     * case has the value.
     *
     * @param cases            the cases scored: every case of the run that did not fail
     * @param noAnswer         the cases that ended without an answer, so were not judged
     * @param judged           the answered cases whose pass is decided
     * @param waiting          the answered cases whose pass waits for the second judge
     * @param passRate         passed of judged
     * @param passRateAllCases passed of all cases
     * @param faithfulness     the mean share of each answer's claims that its tool results support
     * @param relevancy        the mean share of each answer's claims relevant to the question
     * @param toolsUsed        the mean share of each case's required tools that were used
     * @param steps            the mean share of each case's expected steps completed
     * @param callsWasted      the mean share of each case's knowledge and data calls that brought nothing new
     * @param onlySupportCases the share of answers resting only on support cases; null when it was not measured
     * @param overlapAgreement over the settled required statements that word overlap checked, the share where it
     *                         matched the final verdict; null when there is none
     */
    public record FiguresVO(int cases, int answered, int noAnswer, int judged, int passed, int waiting,
                            @Nullable Double passRate, @Nullable Double passRateAllCases,
                            @Nullable Double faithfulness, @Nullable Double relevancy, @Nullable Double toolsUsed,
                            @Nullable Double steps, @Nullable Double callsWasted, @Nullable Double onlySupportCases,
                            @Nullable Double overlapAgreement) {
    }

}
