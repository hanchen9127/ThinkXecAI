package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.converter.AgentConverter;
import com.thinkxecai.evaluation.EvalRunner;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.mapper.EvalCaseMapper;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.dto.AgentDTO;
import com.thinkxecai.model.entity.EvalCaseEntity;
import com.thinkxecai.model.entity.EvalDatasetEntity;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.request.StartEvalRunRequest;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunFiltersVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.KbChunkCountVO;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import com.thinkxecai.rag.mode.AgenticRag;
import com.thinkxecai.rag.mode.RagModeRegistry;
import com.thinkxecai.rag.mode.RunLimits;
import com.thinkxecai.rag.retrieval.RetrievalStrategyRegistry;
import com.thinkxecai.service.EvalRunFacadeService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Starts evaluation runs, retrieval-only (ADR 079) or of an Agentic agent (ADR 097), reads them back, and stops them.
 * One run goes at a time in this backend, and never while a benchmark import or a scoring runs: {@link BackgroundWork}
 * holds the job started here, and any other RUNNING run or scoring row was left by a backend that stopped during it.
 */
@Service
public class EvalRunFacadeServiceImpl implements EvalRunFacadeService {

    private static final String INTERRUPTED = EvalScoringFacadeServiceImpl.RUN_INTERRUPTED;
    /** What an Agentic run's results are stored under, and the k values they are scored at (ADR 097). */
    private static final String AGENTIC_STRATEGY = "agentic";
    private static final List<Integer> AGENTIC_K_VALUES = List.of(3, 5, 10);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Executor executor;
    private final BackgroundWork work;
    private final EvalRunner runner;
    private final RetrievalStrategyRegistry strategyRegistry;
    private final EvalRunMapper runMapper;
    private final EvalDatasetMapper datasetMapper;
    private final EvalCaseMapper caseMapper;
    private final AgentMapper agentMapper;
    private final AgentConverter agentConverter;
    private final RagModeRegistry modeRegistry;
    private final EvalScoringMapper scoringMapper;

    public EvalRunFacadeServiceImpl(@Qualifier("evalRunExecutor") Executor executor, BackgroundWork work,
                                    EvalRunner runner, RetrievalStrategyRegistry strategyRegistry,
                                    EvalRunMapper runMapper, EvalDatasetMapper datasetMapper,
                                    EvalCaseMapper caseMapper, AgentMapper agentMapper,
                                    AgentConverter agentConverter, RagModeRegistry modeRegistry,
                                    EvalScoringMapper scoringMapper) {
        this.executor = executor;
        this.work = work;
        this.runner = runner;
        this.strategyRegistry = strategyRegistry;
        this.runMapper = runMapper;
        this.datasetMapper = datasetMapper;
        this.caseMapper = caseMapper;
        this.agentMapper = agentMapper;
        this.agentConverter = agentConverter;
        this.modeRegistry = modeRegistry;
        this.scoringMapper = scoringMapper;
    }

    @Override
    public EvalRunVO startRun(StartEvalRunRequest request) {
        EvalDatasetEntity dataset = datasetMapper.selectById(request.datasetId());
        if (dataset == null) {
            throw new BizException(404, "Evaluation dataset not found: " + request.datasetId());
        }
        requireOneKind(request);
        boolean agentic = request.agentId() != null;
        List<String> strategies = agentic ? List.of(AGENTIC_STRATEGY) : strategies(request);
        List<Integer> kValues = agentic ? AGENTIC_K_VALUES : kValues(request);
        Map<String, Map<String, Integer>> settings = agentic ? agenticSettings() : settings(strategies);
        EvalRunFiltersVO filters = new EvalRunFiltersVO(request.questionTypes(), request.splits(),
                request.difficulties());

        // The knowledge bases, agent and cases are read under the lock, after the running check, so an import cannot
        // change them between this read and the run's start.
        AtomicReference<EvalRunner.Plan> chosen = new AtomicReference<>();
        UUID runId = work.start(BackgroundWork.Kind.RUN, "An evaluation run is already running.",
                this::stillRunning, () -> {
                    List<UUID> kbIds = datasetMapper.listKbs(dataset.getId()).stream()
                            .map(EvalDatasetKbEntity::getKbId).toList();
                    if (kbIds.isEmpty()) {
                        throw new BizException(400, "datasetId: the dataset has no knowledge bases to search.");
                    }
                    EvalRunAgentVO agent = agentic ? agent(request.agentId(), kbIds) : null;
                    List<EvalCaseEntity> cases = caseMapper.listForRun(dataset.getId(),
                            names(filters.questionTypes()), names(filters.splits()), filters.difficulties());
                    if (cases.isEmpty()) {
                        throw new BizException(400, "No case of the dataset matches the filters.");
                    }
                    for (EvalRunEntity stale : runMapper.listRunning()) {
                        runMapper.fail(stale.getId(), INTERRUPTED);
                    }
                    for (EvalScoringEntity stale : scoringMapper.listRunning()) {
                        scoringMapper.fail(stale.getId(), EvalScoringFacadeServiceImpl.SCORING_INTERRUPTED);
                    }
                    EvalRunEntity run = EvalRunEntity.builder()
                            .datasetId(dataset.getId()).releaseId(dataset.getReleaseId())
                            .manifestSha256(dataset.getManifestSha256())
                            .kind((agentic ? EvalRunVO.Kind.AGENT : EvalRunVO.Kind.RETRIEVAL).name())
                            .agentId(request.agentId()).agent(agentic ? json(agent) : null)
                            .strategies(json(strategies)).strategySettings(json(settings))
                            .kValues(json(kValues)).filters(json(filters))
                            .casesTotal(cases.size())
                            .build();
                    runMapper.insertRunning(run);
                    chosen.set(new EvalRunner.Plan(run.getId(), dataset.getId(), kbIds, cases,
                            request.agentId(), strategies, kValues));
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

    /** Either an agent, or both strategies and k values. */
    private static void requireOneKind(StartEvalRunRequest request) {
        if (request.agentId() != null) {
            if (request.strategies() != null || request.kValues() != null) {
                throw new BizException(400, "agentId: cannot be given with strategies or kValues");
            }
            return;
        }
        if (request.strategies() == null) {
            throw new BizException(400, "strategies: must be given, with kValues, unless agentId is");
        }
        if (request.kValues() == null) {
            throw new BizException(400, "kValues: must be given with strategies");
        }
    }

    private List<String> strategies(StartEvalRunRequest request) {
        requireDistinct("strategies", request.strategies());
        for (String name : request.strategies()) {
            if (!strategyRegistry.names().contains(name)) {
                throw new BizException(400, "strategies: unknown strategy " + name + " (registered: "
                        + String.join(", ", strategyRegistry.names()) + ")");
            }
        }
        return request.strategies();
    }

    private static List<Integer> kValues(StartEvalRunRequest request) {
        requireDistinct("kValues", request.kValues());
        return request.kValues().stream().sorted().toList();
    }

    /**
     * The agent to record, once it is one an Agentic run may use: in Agentic mode, over exactly the dataset's knowledge
     * bases, without optional tools.
     */
    private EvalRunAgentVO agent(UUID agentId, List<UUID> kbIds) {
        AgentDTO agent = agentConverter.toDTO(agentMapper.selectById(agentId));
        if (agent == null) {
            throw new BizException(404, "Agent not found: " + agentId);
        }
        if (!AgenticRag.NAME.equals(agent.getRagMode())) {
            throw new BizException(400, "agentId: the agent is in " + agent.getRagMode() + " mode, not "
                    + AgenticRag.NAME);
        }
        Set<UUID> agentKbs = agent.getAllowedKbs().stream().map(UUID::fromString).collect(Collectors.toSet());
        if (!agentKbs.equals(Set.copyOf(kbIds))) {
            throw new BizException(400, "agentId: the agent's knowledge bases must be exactly the dataset's");
        }
        // The run records packs only, and an optional tool can act outside the chat, as the email tool does.
        if (!agent.getAllowedTools().isEmpty()) {
            throw new BizException(400, "agentId: the agent has optional tools (" + String.join(", ",
                    agent.getAllowedTools()) + "); remove them to evaluate it");
        }
        RunLimits limits = modeRegistry.get(AgenticRag.NAME).limits().orElseThrow();
        return new EvalRunAgentVO(agentId.toString(), agent.getName(), agent.getModel(), agent.getAllowedToolPacks(),
                limits.maxModelCalls(), limits.maxToolCalls());
    }

    /** The settings of the retrieval that Agentic's search tool runs, under the Agentic strategy's name. */
    private Map<String, Map<String, Integer>> agenticSettings() {
        Map<String, Integer> searches = new LinkedHashMap<>();
        modeRegistry.get(AgenticRag.NAME).strategies()
                .forEach(name -> searches.putAll(strategyRegistry.get(name).settings()));
        return Map.of(AGENTIC_STRATEGY, searches);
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
                .kind(EvalRunVO.Kind.valueOf(run.getKind()))
                .agent(StoredJson.read(run.getAgent(), new TypeReference<EvalRunAgentVO>() { }))
                .repeats(run.getRepeats())
                .strategies(StoredJson.read(run.getStrategies(), new TypeReference<>() { }))
                .strategySettings(StoredJson.read(run.getStrategySettings(), new TypeReference<>() { }))
                .kValues(StoredJson.read(run.getKValues(), new TypeReference<>() { }))
                .filters(StoredJson.read(run.getFilters(), new TypeReference<>() { }))
                .embeddingIdentity(StoredJson.read(run.getEmbeddingIdentity(), new TypeReference<EmbeddingIdentity>() { }))
                .knowledgeBases(StoredJson.read(run.getKbChunkCounts(), new TypeReference<List<KbChunkCountVO>>() { }))
                .status(EvalRunVO.Status.valueOf(run.getStatus()))
                .reason(run.getReason())
                .casesTotal(run.getCasesTotal())
                .casesDone(run.getCasesDone())
                .startedAt(run.getStartedAt())
                .finishedAt(run.getFinishedAt())
                .build();
    }

    private static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

}
