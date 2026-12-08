package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.evaluation.metric.RetrievalMetric;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.mapper.EvalRunMapper;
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
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Computes a run's report from its stored results alone (ADR 079): no retrieval, no reading of chunks, knowledge
 * bases or the cases' current evidence, so the report changes only if the stored results do. The results are read
 * in a fixed order (strategy, then case external id) and each mean is rounded once, at the end, so the same results
 * always give the same report.
 */
@Service
public class EvalReportServiceImpl implements EvalReportService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int DECIMALS = 4;

    private final EvalRunMapper runMapper;
    private final EvalResultMapper resultMapper;
    private final List<String> metricOrder;

    public EvalReportServiceImpl(EvalRunMapper runMapper, EvalResultMapper resultMapper,
                                 List<RetrievalMetric> metrics) {
        this.runMapper = runMapper;
        this.resultMapper = resultMapper;
        this.metricOrder = metrics.stream().map(RetrievalMetric::name).toList();
    }

    @Override
    public EvalRunReportVO getReport(UUID runId) {
        EvalRunEntity run = runMapper.selectById(runId);
        if (run == null) {
            throw new BizException(404, "Evaluation run not found: " + runId);
        }
        EvalRunVO.Status status = EvalRunVO.Status.valueOf(run.getStatus());
        if (status == EvalRunVO.Status.RUNNING) {
            throw new BizException(409, "The run is still running; its report is ready once it has completed or "
                    + "been stopped.");
        }
        if (status == EvalRunVO.Status.FAILED) {
            throw new BizException(409, "The run failed, so it has no report: " + run.getReason());
        }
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
                                means.metrics()));
                    }
                }
                byK.add(new KReportVO(k, means(ofStrategy, k, names), byType));
            }
            byStrategy.add(new StrategyReportVO(strategy, byK));
        }
        return new EvalRunReportVO(runId.toString(), status, byStrategy);
    }

    /** The means at {@code k} over the measured results, in their stored order; rounded once, here. */
    private static MeansVO means(List<Scored> results, int k, List<String> names) {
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
        if (measured == 0) {
            return new MeansVO(0, results.size(), null);
        }
        Map<String, Double> metrics = new LinkedHashMap<>();
        for (String name : names) {
            metrics.put(name, rounded(sums.get(name) / measured));
        }
        return new MeansVO(measured, results.size() - measured, metrics);
    }

    private static double rounded(double value) {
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
    private record Scored(String externalId, String strategy, String questionType,
                          Map<String, Map<String, Double>> metrics) {

        static Scored of(EvalCaseResultEntity result) {
            return new Scored(result.getExternalId(), result.getStrategy(), result.getQuestionType(),
                    read(result.getMetrics(), new TypeReference<>() { }));
        }
    }

    private static <T> T read(String json, TypeReference<T> type) {
        if (json == null) {
            return null;
        }
        try {
            return JSON.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored evaluation run could not be read", e);
        }
    }

}
