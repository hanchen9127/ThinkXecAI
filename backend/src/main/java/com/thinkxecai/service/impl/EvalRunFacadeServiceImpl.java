package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.evaluation.EvalRunner;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalRunFiltersVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.KbChunkCountVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.service.EvalRunFacadeService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts retrieval-only evaluation runs, reads them back, and stops them (ADR 079). One run goes at a time in this
 * backend, and never while a benchmark import runs: {@link BackgroundWork} holds the job started here, and any other
 * RUNNING run row was left by a backend that stopped during a run.
 */
@Service
public class EvalRunFacadeServiceImpl implements EvalRunFacadeService {

    private static final String INTERRUPTED = "Interrupted: the backend stopped while the run ran.";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Executor executor;
    private final BackgroundWork work;
    private final EvalRunner runner;
    private final RetrievalStrategyRegistry strategyRegistry;
    private final EvalRunMapper runMapper;
    private final EvalDatasetMapper datasetMapper;
    private final EvalCaseMapper caseMapper;

    public EvalRunFacadeServiceImpl(@Qualifier("evalRunExecutor") Executor executor, BackgroundWork work,
                                    EvalRunner runner, RetrievalStrategyRegistry strategyRegistry,
                                    EvalRunMapper runMapper, EvalDatasetMapper datasetMapper,
                                    EvalCaseMapper caseMapper) {
        this.executor = executor;
        this.work = work;
        this.runner = runner;
        this.strategyRegistry = strategyRegistry;
        this.runMapper = runMapper;
        this.datasetMapper = datasetMapper;
        this.caseMapper = caseMapper;
    }

    @Override
    public EvalRunVO startRun(StartEvalRunRequest request) {
        EvalDatasetEntity dataset = datasetMapper.selectById(request.datasetId());
        if (dataset == null) {
            throw new BizException(404, "Evaluation dataset not found: " + request.datasetId());
        }
        List<String> strategies = request.strategies();
        requireDistinct("strategies", strategies);
        for (String name : strategies) {
            if (!strategyRegistry.names().contains(name)) {
                throw new BizException(400, "strategies: unknown strategy " + name + " (registered: "
                        + String.join(", ", strategyRegistry.names()) + ")");
            }
        }
        requireDistinct("kValues", request.kValues());
        List<Integer> kValues = request.kValues().stream().sorted().toList();
        EvalRunFiltersVO filters = new EvalRunFiltersVO(request.questionTypes(), request.splits(),
                request.difficulties());

        // The knowledge bases and cases are read under the lock, after the running check, so an import cannot
        // change them between this read and the run's start.
        AtomicReference<EvalRunner.Plan> chosen = new AtomicReference<>();
        UUID runId = work.start(BackgroundWork.Kind.RUN, "An evaluation run is already running.",
                this::stillRunning, () -> {
                    List<UUID> kbIds = datasetMapper.listKbs(dataset.getId()).stream()
                            .map(EvalDatasetKbEntity::getKbId).toList();
                    if (kbIds.isEmpty()) {
                        throw new BizException(400, "datasetId: the dataset has no knowledge bases to search.");
                    }
                    List<EvalCaseEntity> cases = caseMapper.listForRun(dataset.getId(),
                            names(filters.questionTypes()), names(filters.splits()), filters.difficulties());
                    if (cases.isEmpty()) {
                        throw new BizException(400, "No case of the dataset matches the filters.");
                    }
                    for (EvalRunEntity stale : runMapper.listRunning()) {
                        runMapper.fail(stale.getId(), INTERRUPTED);
                    }
                    EvalRunEntity run = EvalRunEntity.builder()
                            .datasetId(dataset.getId()).releaseId(dataset.getReleaseId())
                            .manifestSha256(dataset.getManifestSha256())
                            .strategies(json(strategies)).strategySettings(json(settings(strategies)))
                            .kValues(json(kValues)).filters(json(filters))
                            .casesTotal(cases.size())
                            .build();
                    runMapper.insertRunning(run);
                    chosen.set(new EvalRunner.Plan(run.getId(), dataset.getId(), kbIds, cases, strategies, kValues));
                    return run.getId();
                });
        // Read before the worker starts: an accepted run answers RUNNING, however fast the worker finishes.
        EvalRunVO accepted = getRun(runId);
        EvalRunner.Plan plan = chosen.get();
        try {
            executor.execute(() -> {
                try {
                    runner.run(plan, () -> work.stopRequested(runId));
                } finally {
                    work.finished(runId);
                }
            });
        } catch (RuntimeException e) {
            work.finished(runId);
            runMapper.fail(runId, "Failed while starting: the run could not be scheduled.");
            throw e;
        }
        return accepted;
    }

    @Override
    public EvalRunVO getRun(UUID runId) {
        return toVO(find(runId));
    }

    @Override
    public List<EvalRunVO> listRuns(UUID datasetId) {
        if (datasetId != null && datasetMapper.selectById(datasetId) == null) {
            throw new BizException(404, "Evaluation dataset not found: " + datasetId);
        }
        return runMapper.list(datasetId).stream().map(EvalRunFacadeServiceImpl::toVO).toList();
    }

    @Override
    public List<String> listStrategies() {
        return List.copyOf(strategyRegistry.names());
    }

    @Override
    public EvalRunVO stopRun(UUID runId) {
        EvalRunEntity run = find(runId);
        work.requestStop(runId);
        return toVO(run);
    }

    private Map<String, Map<String, Integer>> settings(List<String> strategies) {
        Map<String, Map<String, Integer>> byStrategy = new LinkedHashMap<>();
        strategies.forEach(name -> byStrategy.put(name, strategyRegistry.get(name).settings()));
        return byStrategy;
    }

    private EvalRunEntity find(UUID runId) {
        EvalRunEntity run = runMapper.selectById(runId);
        if (run == null) {
            throw new BizException(404, "Evaluation run not found: " + runId);
        }
        return run;
    }

    /** True while the run is still RUNNING; a finished row counts as not running, even before its worker ends. */
    private boolean stillRunning(UUID runId) {
        EvalRunEntity run = runMapper.selectById(runId);
        return run != null && EvalRunVO.Status.RUNNING.name().equals(run.getStatus());
    }

    private static void requireDistinct(String field, List<?> values) {
        if (new HashSet<>(values).size() != values.size()) {
            throw new BizException(400, field + ": must not repeat a value");
        }
    }

    private static List<String> names(List<? extends Enum<?>> values) {
        return values == null ? null : values.stream().map(Enum::name).toList();
    }

    private static EvalRunVO toVO(EvalRunEntity run) {
        return EvalRunVO.builder()
                .id(run.getId().toString())
                .datasetId(run.getDatasetId().toString())
                .releaseId(run.getReleaseId())
                .manifestSha256(run.getManifestSha256())
                .strategies(read(run.getStrategies(), new TypeReference<>() { }))
                .strategySettings(read(run.getStrategySettings(), new TypeReference<>() { }))
                .kValues(read(run.getKValues(), new TypeReference<>() { }))
                .filters(read(run.getFilters(), new TypeReference<>() { }))
                .embeddingIdentity(read(run.getEmbeddingIdentity(), new TypeReference<EmbeddingIdentity>() { }))
                .knowledgeBases(read(run.getKbChunkCounts(), new TypeReference<List<KbChunkCountVO>>() { }))
                .status(EvalRunVO.Status.valueOf(run.getStatus()))
                .reason(run.getReason())
                .casesTotal(run.getCasesTotal())
                .casesDone(run.getCasesDone())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .build();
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

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

}
