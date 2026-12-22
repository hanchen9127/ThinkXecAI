package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.thinkxecai.evaluation.metric.RetrievalMetric;
import com.thinkxecai.mapper.EvalAgentCaseMapper;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalCaseResultEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.vo.EvalRunReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.KReportVO;
import com.thinkxecai.model.vo.EvalRunReportVO.MeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.QuestionTypeMeansVO;
import com.thinkxecai.model.vo.EvalRunReportVO.StrategyReportVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.service.EvalReportService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import static com.thinkxecai.service.impl.StoredJson.read;

/**
 * Computes a run's report from its stored results alone (ADR 079): no retrieval, no reading of chunks, knowledge
 * bases or the cases' current evidence, so the report changes only if the stored results do. The results are read
 * in a fixed order (strategy, then case external id) and each mean is rounded once, at the end, so the same results
 * always give the same report.
 */
@Service
public class EvalReportServiceImpl implements EvalReportService {

    private static final int DECIMALS = 4;

    private final FinishedRuns finishedRuns;
    private final EvalResultMapper resultMapper;
    private final EvalAgentCaseMapper agentCaseMapper;
    private final List<String> metricOrder;

    public EvalReportServiceImpl(FinishedRuns finishedRuns, EvalResultMapper resultMapper,
                                 EvalAgentCaseMapper agentCaseMapper, List<RetrievalMetric> metrics) {
        this.finishedRuns = finishedRuns;
        this.resultMapper = resultMapper;
        this.agentCaseMapper = agentCaseMapper;
        this.metricOrder = metrics.stream().map(RetrievalMetric::name).toList();
    }

    @Override
    public EvalRunReportVO getReport(UUID runId) {
        EvalRunEntity run = finishedRuns.require(runId);
        EvalRunVO.Status status = EvalRunVO.Status.valueOf(run.getStatus());
        List<String> strategies = read(run.getStrategies(), new TypeReference<>() { });
        List<Integer> kValues = read(run.getKValues(), new TypeReference<List<Integer>>() { }).stream()
                .sorted().toList();
        List<Scored> results = resultMapper.listByRunId(runId).stream().map(Scored::of).toList();
        List<String> names = metricNames(results);

        List<StrategyReportVO> byStrategy = new ArrayList<>();
        for (String strategy : strategies) {
            List<Scored> ofStrategy = results.stream().filter(result -> result.strategy().equals(strategy)).toList();
            List<KReportVO> byK = new ArrayList<>();
            for (int k : kValues) {
                List<QuestionTypeMeansVO> byType = new ArrayList<>();
                for (QuestionType type : QuestionType.values()) {
                    List<Scored> ofType = ofStrategy.stream()
                            .filter(result -> result.questionType().equals(type.name())).toList();
                    if (!ofType.isEmpty()) {
                        MeansVO means = means(ofType, k, names);
                        byType.add(new QuestionTypeMeansVO(type, means.measured(), means.notMeasured(),
                                means.metrics(), means.sd()));
                    }
                }
                byK.add(new KReportVO(k, means(ofStrategy, k, names), byType));
            }
            byStrategy.add(new StrategyReportVO(strategy, byK));
        }
        boolean agentic = EvalRunVO.Kind.valueOf(run.getKind()) == EvalRunVO.Kind.AGENT;
        return new EvalRunReportVO(runId.toString(), status, byStrategy,
                agentic ? AgenticReport.of(agentCaseMapper.listByRunId(runId)) : null);
    }

    /**
     * The means at {@code k} over the measured results, in their stored order: each repeat's means, then their mean
     * and spread over the repeats (ADR 100); rounded once, at the end. A retrieval run has one repeat, so no spread.
     */
    private static MeansVO means(List<Scored> results, int k, List<String> names) {
        Map<Integer, List<Scored>> byRepeat = new TreeMap<>();
        results.forEach(result -> byRepeat.computeIfAbsent(result.repeat(), repeat -> new ArrayList<>()).add(result));
        int measured = 0;
        Map<String, List<Double>> repeatMeans = new LinkedHashMap<>();
        names.forEach(name -> repeatMeans.put(name, new ArrayList<>()));
        for (List<Scored> repeat : byRepeat.values()) {
            Sums sums = sums(repeat, k, names);
            measured += sums.measured();
            for (String name : names) {
                repeatMeans.get(name).add(sums.measured() == 0 ? null : sums.byName().get(name) / sums.measured());
            }
        }
        if (measured == 0) {
            return new MeansVO(0, results.size(), null, null);
        }
        Map<String, Double> metrics = new LinkedHashMap<>();
        Map<String, Double> sd = new LinkedHashMap<>();
        for (String name : names) {
            Spread spread = Spread.of(repeatMeans.get(name));
            metrics.put(name, spread.mean());
            sd.put(name, spread.sd());
        }
        boolean spread = sd.values().stream().anyMatch(Objects::nonNull);
        return new MeansVO(measured, results.size() - measured, metrics, spread ? sd : null);
    }

    /** One repeat's sums at {@code k} by metric name, over its {@code measured} results. */
    private record Sums(int measured, Map<String, Double> byName) {
    }

    private static Sums sums(List<Scored> results, int k, List<String> names) {
        int measured = 0;
        Map<String, Double> sums = new LinkedHashMap<>();
        for (Scored result : results) {
            Map<String, Double> atK = result.metrics() == null ? null : result.metrics().get(Integer.toString(k));
            if (atK == null) {
                continue;
            }
            measured++;
            for (String name : names) {
                Double value = atK.get(name);
                if (value == null) {
                    // Every measured result of a run has every metric it was scored with; a gap is not a 0.
                    throw new IllegalStateException("A stored result of case " + result.externalId() + " has no "
                            + name + " at k " + k);
                }
                sums.merge(name, value, Double::sum);
            }
        }
        return new Sums(measured, sums);
    }

    static double rounded(double value) {
        return BigDecimal.valueOf(value).setScale(DECIMALS, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * The stored metric names: in the metric beans' order, then any no bean gives today, by name. Read from the
     * results, not the beans, so a metric added later does not appear, as missing, in the reports of earlier runs.
     */
    private List<String> metricNames(List<Scored> results) {
        Set<String> stored = new TreeSet<>();
        for (Scored result : results) {
            if (result.metrics() != null) {
                result.metrics().values().forEach(atK -> stored.addAll(atK.keySet()));
            }
        }
        Set<String> names = new LinkedHashSet<>();
        metricOrder.stream().filter(stored::contains).forEach(names::add);
        names.addAll(stored);
        return List.copyOf(names);
    }

    /** One stored result, its metrics read: {@code {"<k>": {"<metric>": value}}}, null when not measured. */
    private record Scored(String externalId, int repeat, String strategy, String questionType,
                          Map<String, Map<String, Double>> metrics) {

        static Scored of(EvalCaseResultEntity result) {
            return new Scored(result.getExternalId(), result.getRepeat(), result.getStrategy(),
                    result.getQuestionType(), read(result.getMetrics(), new TypeReference<>() { }));
        }
    }

}
