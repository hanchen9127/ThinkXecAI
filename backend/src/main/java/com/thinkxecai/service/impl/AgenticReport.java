package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.thinkxecai.evaluation.metric.SetScores;
import com.thinkxecai.model.AgentCaseOutcome;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalAgentCaseEntity;
import com.thinkxecai.model.entity.EvalAgentCaseRowEntity;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticFiguresVO;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticQuestionTypeVO;
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.OutcomeCountVO;
import com.thinkxecai.model.vo.EvalRunReportVO.SetMeansVO;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * The {@code agentic} part of an agent run's report (ADR 097), from its stored cases alone. A failed case is counted
 * and left out of every mean: what it had used by then says nothing about a run that worked.
 */
final class AgenticReport {

    private AgenticReport() {
    }

    /** @param cases in a fixed order, so the same cases always sum to the same means */
    static AgenticReportVO of(List<EvalAgentCaseRowEntity> cases) {
        List<AgenticQuestionTypeVO> byType = Arrays.stream(QuestionType.values())
                .map(type -> new AgenticQuestionTypeVO(type, figures(cases.stream()
                        .filter(row -> row.getQuestionType().equals(type.name())).toList())))
                .filter(type -> type.figures().cases() > 0).toList();
        return new AgenticReportVO(figures(cases), byType);
    }

    /** The figures of {@code cases} alone; a comparison gives them for the cases its scorings share. */
    static AgenticFiguresVO figures(List<EvalAgentCaseRowEntity> cases) {
        List<EvalAgentCaseRowEntity> ended = cases.stream()
                .filter(row -> outcome(row) != AgentCaseOutcome.FAILED).toList();
        List<OutcomeCountVO> outcomes = Arrays.stream(AgentCaseOutcome.values())
                .filter(outcome -> outcome != AgentCaseOutcome.FAILED)
                .map(outcome -> new OutcomeCountVO(outcome,
                        (int) ended.stream().filter(row -> outcome(row) == outcome).count()))
                .toList();
        return new AgenticFiguresVO(cases.size(), cases.size() - ended.size(), outcomes,
                mean(ended, EvalAgentCaseEntity::getTurns), mean(ended, EvalAgentCaseEntity::getModelCalls),
                mean(ended, EvalAgentCaseEntity::getToolCalls),
                mean(ended, EvalAgentCaseEntity::getMaxPromptTokens), mean(ended, EvalAgentCaseEntity::getTotalTokens),
                mean(ended, EvalAgentCaseEntity::getToolResultChars),
                scores(ended, EvalAgentCaseEntity::getSectionMetrics),
                scores(ended, EvalAgentCaseEntity::getRecordMetrics));
    }

    private static SetMeansVO scores(List<EvalAgentCaseRowEntity> cases, Function<EvalAgentCaseEntity, String> column) {
        List<SetScores> measured = cases.stream().map(column)
                .map(json -> StoredJson.read(json, new TypeReference<SetScores>() { }))
                .filter(Objects::nonNull).toList();
        return new SetMeansVO(measured.size(), mean(measured, SetScores::recall), mean(measured, SetScores::precision));
    }

    /** Over the items with a value; null when none has one. Rounded once, here. */
    private static <T> Double mean(List<T> items, Function<? super T, ? extends Number> value) {
        double sum = 0;
        int count = 0;
        for (T item : items) {
            Number number = value.apply(item);
            if (number != null) {
                sum += number.doubleValue();
                count++;
            }
        }
        return count == 0 ? null : (Double) EvalReportServiceImpl.rounded(sum / count);
    }

    private static AgentCaseOutcome outcome(EvalAgentCaseEntity row) {
        return AgentCaseOutcome.valueOf(row.getOutcome());
    }

}
