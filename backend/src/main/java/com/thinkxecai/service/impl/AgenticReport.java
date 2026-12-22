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
import com.thinkxecai.model.vo.EvalRunReportVO.AgenticSpreadVO;
import com.thinkxecai.model.vo.EvalRunReportVO.OutcomeCountVO;
import com.thinkxecai.model.vo.EvalRunReportVO.SetMeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.SetSpreadVO;
import java.util.ArrayList;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The {@code agentic} part of an agent run's report (ADR 097), from its stored cases alone. A failed case is counted
 * and left out of every mean: what it had used by then says nothing about a run that worked. Over several repeats (ADR
 * 100) each figure is computed per repeat, then given as the mean of the repeats' figures and their spread.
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

    /** One repeat's unrounded figures, over its cases that did not fail. */
    private record Repeat(Double modelCalls, Double toolCalls, Double maxPromptTokens, Double totalTokens,
                          Double toolResultChars, Double sectionRecall, Double sectionPrecision, Double recordRecall,
                          Double recordPrecision) {

        static Repeat of(List<EvalAgentCaseRowEntity> ended) {
            List<SetScores> sections = scores(ended, EvalAgentCaseEntity::getSectionMetrics);
            List<SetScores> records = scores(ended, EvalAgentCaseEntity::getRecordMetrics);
            return new Repeat(mean(ended, EvalAgentCaseEntity::getModelCalls),
                    mean(ended, EvalAgentCaseEntity::getToolCalls),
                    mean(ended, EvalAgentCaseEntity::getMaxPromptTokens),
                    mean(ended, EvalAgentCaseEntity::getTotalTokens),
                    mean(ended, EvalAgentCaseEntity::getToolResultChars),
                    mean(sections, SetScores::recall), mean(sections, SetScores::precision),
                    mean(records, SetScores::recall), mean(records, SetScores::precision));
        }
    }

    private static AgenticFiguresVO figures(List<EvalAgentCaseRowEntity> cases) {
        List<EvalAgentCaseRowEntity> ended = cases.stream()
                .filter(row -> outcome(row) != AgentCaseOutcome.FAILED).toList();
        List<OutcomeCountVO> outcomes = Arrays.stream(AgentCaseOutcome.values())
                .filter(outcome -> outcome != AgentCaseOutcome.FAILED)
                .map(outcome -> new OutcomeCountVO(outcome,
                        (int) ended.stream().filter(row -> outcome(row) == outcome).count()))
                .toList();
        Map<Integer, List<EvalAgentCaseRowEntity>> byRepeat = new TreeMap<>();
        cases.forEach(row -> byRepeat.computeIfAbsent(row.getRepeat(), repeat -> new ArrayList<>()));
        ended.forEach(row -> byRepeat.get(row.getRepeat()).add(row));
        List<Repeat> repeats = byRepeat.values().stream().map(Repeat::of).toList();
        Spread modelCalls = spread(repeats, Repeat::modelCalls);
        Spread toolCalls = spread(repeats, Repeat::toolCalls);
        Spread maxPrompt = spread(repeats, Repeat::maxPromptTokens);
        Spread total = spread(repeats, Repeat::totalTokens);
        Spread characters = spread(repeats, Repeat::toolResultChars);
        Spread sectionRecall = spread(repeats, Repeat::sectionRecall);
        Spread sectionPrecision = spread(repeats, Repeat::sectionPrecision);
        Spread recordRecall = spread(repeats, Repeat::recordRecall);
        Spread recordPrecision = spread(repeats, Repeat::recordPrecision);
        AgenticSpreadVO sd = repeats.size() < 2 ? null : new AgenticSpreadVO(modelCalls.sd(), toolCalls.sd(),
                maxPrompt.sd(), total.sd(), characters.sd(),
                new SetSpreadVO(sectionRecall.sd(), sectionPrecision.sd()),
                new SetSpreadVO(recordRecall.sd(), recordPrecision.sd()));
        return new AgenticFiguresVO(cases.size(), cases.size() - ended.size(), outcomes, modelCalls.mean(),
                toolCalls.mean(), maxPrompt.mean(), total.mean(), characters.mean(),
                new SetMeansVO(scores(ended, EvalAgentCaseEntity::getSectionMetrics).size(), sectionRecall.mean(),
                        sectionPrecision.mean()),
                new SetMeansVO(scores(ended, EvalAgentCaseEntity::getRecordMetrics).size(), recordRecall.mean(),
                        recordPrecision.mean()),
                sd);
    }

    private static Spread spread(List<Repeat> repeats, Function<Repeat, Double> figure) {
        return Spread.of(repeats.stream().map(figure).toList());
    }

    private static List<SetScores> scores(List<EvalAgentCaseRowEntity> cases,
                                          Function<EvalAgentCaseEntity, String> column) {
        return cases.stream().map(column)
                .map(json -> StoredJson.read(json, new TypeReference<SetScores>() { }))
                .filter(Objects::nonNull).toList();
    }

    /** Over the items with a value, unrounded; null when none has one. */
    private static <T> Double mean(List<T> items, Function<? super T, ? extends Number> value) {
        return Spread.meanOf(items.stream().map(value).toList());
    }

    private static AgentCaseOutcome outcome(EvalAgentCaseEntity row) {
        return AgentCaseOutcome.valueOf(row.getOutcome());
    }

}
