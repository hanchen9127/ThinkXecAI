package com.thinkxecai.model.vo;

import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;

/**
 * A run's retrieval metrics (ADR 079): for each strategy and k, the mean of each metric over the measured cases,
 * overall and by question type, computed from the stored results only. {@code status} is COMPLETED or STOPPED; a
 * stopped run's report covers the cases it finished.
 */
public record EvalRunReportVO(String runId, EvalRunVO.Status status, List<StrategyReportVO> strategies) {

    /** One strategy, at each of the run's k values in ascending order. */
    public record StrategyReportVO(String strategy, List<KReportVO> byK) {
    }

    /** One k: overall, and for each question type that has cases, in the enum's order. */
    public record KReportVO(int k, MeansVO overall, List<QuestionTypeMeansVO> byQuestionType) {
    }

    /**
     * @param notMeasured cases without aligned document evidence: retrieved, not scored, not in the means
     * @param metrics     each metric's mean by name, to 4 decimals, in the metrics' order; null when no case was
     *                    measured (every measured case has every metric, so the means are all there or none is)
     */
    public record MeansVO(int measured, int notMeasured, @Nullable Map<String, Double> metrics) {
    }

    /** {@link MeansVO} for the cases of one question type. */
    public record QuestionTypeMeansVO(QuestionType questionType, int measured, int notMeasured,
                                    @Nullable Map<String, Double> metrics) {
    }

}
