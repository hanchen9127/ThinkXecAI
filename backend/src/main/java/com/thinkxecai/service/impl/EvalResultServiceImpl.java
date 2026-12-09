package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.evaluation.metric.RetrievalMetric;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalResultMapper;
import com.thinkxecai.model.CaseSplit;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalCaseResultRowEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.vo.ChunkRefVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.CaseResultVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.RankedSectionVO;
import com.thinkxecai.model.vo.EvalCaseResultsVO.RelevantSectionVO;
import com.thinkxecai.service.EvalResultService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reads a run's results per case (ADR 080) from what the run stored: the ranking it retrieved at its largest k, cut
 * here to k; the relevant sections it was measured on; and the metrics it computed at k. Nothing is retrieved or
 * computed again; only the sections' names are read now, so a section deleted since keeps its rank without names.
 */
@Service
public class EvalResultServiceImpl implements EvalResultService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String RECALL = "recall";

    private final FinishedRuns finishedRuns;
    private final EvalResultMapper resultMapper;
    private final ChunkNames chunkNames;
    private final List<String> metricOrder;

    public EvalResultServiceImpl(FinishedRuns finishedRuns, EvalResultMapper resultMapper, ChunkNames chunkNames,
                                 List<RetrievalMetric> metrics) {
        this.finishedRuns = finishedRuns;
        this.resultMapper = resultMapper;
        this.chunkNames = chunkNames;
        this.metricOrder = metrics.stream().map(RetrievalMetric::name).toList();
    }

    @Override
    public EvalCaseResultsVO getCaseResults(UUID runId, String strategy, Integer k, boolean missesOnly) {
        if (strategy == null || strategy.isBlank()) {
            throw new BizException(400, "strategy: must be given");
        }
        if (k == null) {
            throw new BizException(400, "k: must be given");
        }
        EvalRunEntity run = finishedRuns.require(runId);
        List<String> strategies = read(run.getStrategies(), new TypeReference<>() { });
        if (!strategies.contains(strategy)) {
            throw new BizException(400, "strategy: the run did not use " + strategy + " (it used: "
                    + String.join(", ", strategies) + ")");
        }
        List<Integer> kValues = read(run.getKValues(), new TypeReference<List<Integer>>() { }).stream()
                .sorted().toList();
        if (!kValues.contains(k)) {
            throw new BizException(400, "k: the run did not measure k " + k + " (it measured: "
                    + kValues.stream().map(String::valueOf).collect(Collectors.joining(", ")) + ")");
        }

        List<Stored> stored = new ArrayList<>();
        for (EvalCaseResultRowEntity row : resultMapper.listCaseResults(runId, strategy)) {
            Stored result = Stored.of(row, k);
            if (!missesOnly || result.missed()) {
                stored.add(result);
            }
        }
        Set<UUID> chunkIds = new HashSet<>();
        stored.forEach(result -> {
            chunkIds.addAll(result.ranked());
            chunkIds.addAll(result.relevant());
        });
        Map<UUID, ChunkRefVO> names = chunkNames.byId(chunkIds);

        List<CaseResultVO> cases = new ArrayList<>();
        for (Stored result : stored) {
            List<RankedSectionVO> ranked = new ArrayList<>();
            for (int i = 0; i < result.ranked().size(); i++) {
                UUID id = result.ranked().get(i);
                ranked.add(new RankedSectionVO(i + 1, names.get(id), result.relevant().contains(id)));
            }
            List<RelevantSectionVO> relevant = new ArrayList<>();
            for (UUID id : result.relevant()) {
                int index = result.ranked().indexOf(id);
                relevant.add(new RelevantSectionVO(names.get(id), index < 0 ? null : index + 1));
            }
            EvalCaseResultRowEntity row = result.row();
            cases.add(new CaseResultVO(row.getCaseId().toString(), row.getExternalId(), row.getQuestion(),
                    QuestionType.valueOf(row.getQuestionType()), row.getDifficulty(), CaseSplit.valueOf(row.getSplit()),
                    result.atK() != null, ordered(result.atK()), relevant, ranked));
        }
        return new EvalCaseResultsVO(runId.toString(), strategy, k, missesOnly, cases);
    }

    /**
     * A stored result read at k: the ranking cut to its top k, the relevant set as stored, and the metrics at k (null
     * when the case was not measured).
     */
    private record Stored(EvalCaseResultRowEntity row, List<UUID> ranked, List<UUID> relevant,
                          Map<String, Double> atK) {

        static Stored of(EvalCaseResultRowEntity row, int k) {
            List<UUID> retrieved = read(row.getRetrieved(), new TypeReference<List<UUID>>() { });
            Map<String, Map<String, Double>> metrics = read(row.getMetrics(), new TypeReference<>() { });
            return new Stored(row, retrieved.subList(0, Math.min(k, retrieved.size())),
                    read(row.getRelevant(), new TypeReference<List<UUID>>() { }),
                    metrics == null ? null : metrics.get(Integer.toString(k)));
        }

        /** A measured case that found nothing relevant in its top k. */
        boolean missed() {
            if (atK == null) {
                return false;
            }
            Double recall = atK.get(RECALL);
            if (recall == null) {
                throw new IllegalStateException("A stored result of case " + row.getExternalId() + " has no recall");
            }
            return recall == 0.0;
        }
    }

    /**
     * The metrics in the metric beans' order, then any other stored name by name, as the report orders them; JSONB
     * does not keep the order they were stored in.
     */
    private Map<String, Double> ordered(Map<String, Double> atK) {
        if (atK == null) {
            return null;
        }
        Map<String, Double> ordered = new LinkedHashMap<>();
        metricOrder.stream().filter(atK::containsKey).forEach(name -> ordered.put(name, atK.get(name)));
        new TreeMap<>(atK).forEach(ordered::putIfAbsent);
        return ordered;
    }

    private static <T> T read(String json, TypeReference<T> type) {
        if (json == null) {
            return null;
        }
        try {
            return JSON.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A stored evaluation result could not be read", e);
        }
    }
}
