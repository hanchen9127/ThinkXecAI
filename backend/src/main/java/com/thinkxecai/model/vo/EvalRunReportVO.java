package com.thinkxecai.model.vo;

import com.thinkxecai.model.AgentCaseOutcome;
import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A run's retrieval metrics (ADR 079): for each strategy and k, the mean of each metric over the measured cases,
 * overall and by question type, computed from the stored results only. {@code status} is COMPLETED or STOPPED; a
 * stopped run's report covers the cases it finished.
 *
 * @param agentic how an agent run's cases went (ADR 097, ADR 100); null for a retrieval run
 */
public record EvalRunReportVO(String runId, EvalRunVO.Status status, List<StrategyReportVO> strategies,
                              @Nullable AgenticReportVO agentic) {

    /** One strategy, at each of the run's k values in ascending order. */
    public record StrategyReportVO(String strategy, List<KReportVO> byK) {
    }

    /** One k: overall, and for each question type that has cases, in the enum's order. */
    public record KReportVO(int k, MeansVO overall, List<QuestionTypeMeansVO> byQuestionType) {
    }

    /**
     * @param notMeasured cases without aligned document evidence: retrieved, not scored, not in the means
     * @param metrics     each metric's mean by name, to 4 decimals, in the metrics' order; null when no case was
     *                    measured (every measured case has every metric, so the means are all there or none is). In an
     *                    agent run, the mean of each repeat's mean (ADR 100)
     * @param sd          each metric's sample standard deviation over an agent run's repeats, by name, to 4 decimals;
     *                    null for a retrieval run, a run of one repeat, or when fewer than two repeats were measured
     */
    public record MeansVO(int measured, int notMeasured, @Nullable Map<String, Double> metrics,
                          @Nullable Map<String, Double> sd) {
    }

    /** {@link MeansVO} for the cases of one question type. */
    public record QuestionTypeMeansVO(QuestionType questionType, int measured, int notMeasured,
                                    @Nullable Map<String, Double> metrics, @Nullable Map<String, Double> sd) {
    }

    /** An agent run's figures: over all its cases, and for each question type that has cases, in the enum's order. */
    public record AgenticReportVO(AgenticFiguresVO overall, List<AgenticQuestionTypeVO> byQuestionType) {
    }

    /** {@link AgenticFiguresVO} for the cases of one question type. */
    public record AgenticQuestionTypeVO(QuestionType questionType, AgenticFiguresVO figures) {
    }

    /**
     * Counts, and means to 4 decimals over the cases that did not fail. A mean is null when no such case has the value;
     * the tokens are over the cases whose model replies gave usage. Over several repeats (ADR 100), each mean is the
     * mean of the repeats' means, and the counts are totals over the repeats.
     *
     * @param cases           the cases stored, each repeat once, failed ones too
     * @param outcomes        how the cases that did not fail ended: each outcome but FAILED, 0 when none ended so
     * @param maxPromptTokens the mean of each case's largest prompt
     * @param sections        over every section a case's knowledge tools returned, whatever its rank
     * @param records         over every record a case's data tools returned
     * @param sd              the means' sample standard deviations over the repeats; null with one repeat
     */
    public record AgenticFiguresVO(int cases, int failed, List<OutcomeCountVO> outcomes, @Nullable Double modelCalls,
                                   @Nullable Double toolCalls, @Nullable Double maxPromptTokens,
                                   @Nullable Double totalTokens, @Nullable Double toolResultChars, SetMeansVO sections,
                                   SetMeansVO records, @Nullable AgenticSpreadVO sd) {
    }

    /** {@link AgenticFiguresVO}'s means, as standard deviations to 4 decimals; each null with fewer than two values. */
    public record AgenticSpreadVO(@Nullable Double modelCalls, @Nullable Double toolCalls,
                                  @Nullable Double maxPromptTokens, @Nullable Double totalTokens,
                                  @Nullable Double toolResultChars, SetSpreadVO sections, SetSpreadVO records) {
    }

    /** {@link SetMeansVO}'s means, as standard deviations. */
    public record SetSpreadVO(@Nullable Double recall, @Nullable Double precision) {
    }

    /** How many cases ended with one outcome. */
    public record OutcomeCountVO(AgentCaseOutcome outcome, int cases) {
    }

    /** Mean recall and precision over the {@code measured} cases, those that expect any; null when there is none. */
    public record SetMeansVO(int measured, @Nullable Double recall, @Nullable Double precision) {
    }

}
