package com.thinkxecai.evaluation;

import com.thinkxecai.evaluation.metric.RetrievalMetric;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalResultEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Scores one ranking of a case at every k with every metric (ADR 079), the same way for both kinds of run. */
@Component
@RequiredArgsConstructor
class RankingScorer {

    private final List<RetrievalMetric> metrics;

    /** The case's result row under {@code strategy}; its metrics are null when no evidence of the case aligned. */
    EvalResultEntity result(EvalRunner.Plan plan, EvalCaseEntity evalCase, String strategy, List<UUID> ranked) {
        Set<UUID> relevant = CaseEvidence.sections(evalCase);
        return EvalResultEntity.builder()
                .runId(plan.runId()).caseId(evalCase.getId()).strategy(strategy)
                .retrieved(EvalJson.write(ranked)).relevant(EvalJson.write(relevant))
                .metrics(relevant.isEmpty() ? null : EvalJson.write(scores(ranked, relevant, plan.kValues())))
                .build();
    }

    /** {@code {"<k>": {"<metric>": value}}}, every metric at every k from the one ranking. */
    private Map<String, Map<String, Double>> scores(List<UUID> ranked, Set<UUID> relevant, List<Integer> kValues) {
        Map<String, Map<String, Double>> byK = new LinkedHashMap<>();
        for (int k : kValues) {
            Map<String, Double> values = new LinkedHashMap<>();
            for (RetrievalMetric metric : metrics) {
                values.put(metric.name(), metric.score(ranked, relevant, k));
            }
            byK.put(Integer.toString(k), values);
        }
        return byK;
    }

}
