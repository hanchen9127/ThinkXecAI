package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.evaluation.scoring.AnswerScorer;
import com.thinkxecai.evaluation.scoring.Count;
import com.thinkxecai.evaluation.scoring.Judge;
import com.thinkxecai.evaluation.scoring.JudgePrompts;
import com.thinkxecai.evaluation.scoring.ScoredCases;
import com.thinkxecai.evaluation.scoring.ScoringReport;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.entity.EvalDatasetKbEntity;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.entity.EvalScoredCaseEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;
import com.thinkxecai.service.EvalScoringFacadeService;
import jakarta.annotation.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts, stops and resumes scorings of completed Agentic runs (ADR 099). A scoring is a background job like a run
 * (ADR 079): {@link BackgroundWork} holds it, so no run, other scoring or import starts while it runs. A RUNNING run or
 * scoring row that is not the job held here was left by a backend that stopped, and is failed as interrupted. Reads
 * compute pass, shares and means from the stored verdicts; the second judge settles what waits, once.
 */
@Service
public class EvalScoringFacadeServiceImpl implements EvalScoringFacadeService {

    /** The setting that names the support cases' corpus, named when it is wrong. */
    static final String SUPPORT_CORPUS = "THINKXECAI_SUPPORT_CORPUS";

    static final String RUN_INTERRUPTED = "Interrupted: the backend stopped while the run ran.";
    static final String SCORING_INTERRUPTED = "Interrupted: the backend stopped while the scoring ran.";
    private static final String ALREADY_RUNNING = "An answer scoring is already running.";
    private static final String SETTLED = "The item is already settled; its verdict is final.";

    private final Executor executor;
    private final BackgroundWork work;
    private final AnswerScorer scorer;
    private final Judge judge;
    private final EvalScoringMapper scoringMapper;
    private final EvalRunMapper runMapper;
    private final EvalDatasetMapper datasetMapper;
    private final DataToolPackRegistry packs;
    private final ObjectMapper objectMapper;
    private final String supportCorpus;
    private final ScoredCases scoredCases;

    public EvalScoringFacadeServiceImpl(@Qualifier("evalRunExecutor") Executor executor, BackgroundWork work,
                                        AnswerScorer scorer, Judge judge, EvalScoringMapper scoringMapper,
                                        EvalRunMapper runMapper, EvalDatasetMapper datasetMapper,
                                        DataToolPackRegistry packs, ObjectMapper objectMapper,
                                        @Value("${thinkxecai.evaluation.support-corpus:}") String supportCorpus) {
        this.executor = executor;
        this.work = work;
        this.scorer = scorer;
        this.judge = judge;
        this.scoringMapper = scoringMapper;
        this.runMapper = runMapper;
        this.datasetMapper = datasetMapper;
        this.packs = packs;
        this.objectMapper = objectMapper;
        this.supportCorpus = supportCorpus == null ? "" : supportCorpus.strip();
        this.scoredCases = new ScoredCases(objectMapper);
    }

    @Override
    public List<EvalScoringVO> listScorings(UUID runId) {
        if (runMapper.selectById(runId) == null) {
            throw new BizException(404, "Evaluation run not found: " + runId);
        }
        return scoringMapper.listByRun(runId).stream().map(EvalScoringFacadeServiceImpl::toVO).toList();
    }

    @Override
    public EvalScoringVO getScoring(UUID scoringId) {
        return toVO(find(scoringId));
    }

    @Override
    public EvalScoringReportVO getReport(UUID scoringId) {
        requireCompleted(scoringId);
        Map<UUID, List<EvalVerdictEntity>> verdicts = verdictsByCase(scoringId);
        return ScoringReport.of(scoringId.toString(), scoringMapper.listScoredCases(scoringId).stream()
                .map(row -> scoredCases.of(row, verdicts.getOrDefault(row.getCaseId(), List.of()))).toList());
    }

    @Override
    public List<EvalScoredCaseVO> listResults(UUID scoringId) {
        requireCompleted(scoringId);
        Map<UUID, List<EvalVerdictEntity>> verdicts = verdictsByCase(scoringId);
        return scoringMapper.listScoredCases(scoringId).stream()
                .map(row -> scoredCases.vo(row, verdicts.getOrDefault(row.getCaseId(), List.of()))).toList();
    }

    @Override
    public List<EvalWaitingItemVO> listWaiting(UUID scoringId) {
        EvalScoringEntity scoring = find(scoringId);
        List<EvalVerdictEntity> waiting = scoringMapper.listWaiting(scoringId);
        if (waiting.isEmpty()) {
            return List.of();
        }
        EvalRunEntity run = runMapper.selectById(scoring.getRunId());
        AnswerScorer.Plan plan = plan(scoringId, run, agent(run), null);
        Map<UUID, AnswerScorer.Shown> shown = new HashMap<>();
        List<EvalWaitingItemVO> items = new ArrayList<>();
        for (EvalVerdictEntity item : waiting) {
            AnswerScorer.Shown of = shown.computeIfAbsent(item.getCaseId(), caseId -> scorer.show(plan, caseId));
            if (of == null || of.answer() == null) {
                continue; // its case or session was deleted by hand: nothing is left to judge
            }
            EvalVerdictEntity.Kind kind = EvalVerdictEntity.Kind.valueOf(item.getKind());
            String statement = switch (kind) {
                case REQUIRED -> of.required().get(item.getPosition());
                case FORBIDDEN -> of.forbidden().get(item.getPosition());
                case FAITHFULNESS, RELEVANCY -> null;
            };
            List<String> claims = statement != null ? null
                    : claims(scoringMapper.selectScoredCase(scoringId, item.getCaseId()));
            items.add(new EvalWaitingItemVO(item.getId().toString(), kind.name(), of.question(), of.answer(),
                    statement, claims, kind == EvalVerdictEntity.Kind.FAITHFULNESS ? of.toolResults() : null));
        }
        return items;
    }

    @Override
    @Transactional
    public EvalScoredCaseVO settle(UUID scoringId, UUID itemId, SettleVerdictRequest request) {
        find(scoringId);
        EvalVerdictEntity item = scoringMapper.selectVerdict(scoringId, itemId);
        if (item == null) {
            throw new BizException(404, "Waiting item not found: " + itemId);
        }
        if (item.getVerdict() != null) {
            throw new BizException(409, SETTLED);
        }
        EvalVerdictEntity.Kind kind = EvalVerdictEntity.Kind.valueOf(item.getKind());
        boolean statement = kind == EvalVerdictEntity.Kind.REQUIRED || kind == EvalVerdictEntity.Kind.FORBIDDEN;
        String verdict;
        if (statement) {
            if (request.getHolds() == null || request.getCounted() != null || request.getTotal() != null) {
                throw new BizException(400, "A statement's verdict is holds, true or false, without counted or "
                        + "total.");
            }
            verdict = json(Map.of("holds", request.getHolds()));
        } else {
            verdict = json(count(request, scoringMapper.selectScoredCase(scoringId, item.getCaseId())));
        }
        if (scoringMapper.settle(itemId, verdict, request.getReason().strip(), request.getJudge().strip()) == 0) {
            throw new BizException(409, SETTLED);
        }
        if (!statement) {
            scoringMapper.settleScore(scoringId, item.getCaseId(), kind.name(), verdict);
        }
        return scoredCases.vo(scoringMapper.selectScoredCase(scoringId, item.getCaseId()),
                scoringMapper.listVerdicts(scoringId, item.getCaseId()));
    }

    /** A score's verdict: of all the answer's claims, as many as the judge gave when it gave them. */
    private Count count(SettleVerdictRequest request, EvalScoredCaseEntity scored) {
        if (request.getHolds() != null || request.getCounted() == null || request.getTotal() == null) {
            throw new BizException(400, "A score's verdict is counted and total, without holds.");
        }
        Count count;
        try {
            count = new Count(request.getCounted(), request.getTotal());
        } catch (IllegalArgumentException e) {
            throw new BizException(400, "counted must be from 0 to total; " + e.getMessage() + " is not.");
        }
        List<String> claims = claims(scored);
        if (claims != null && claims.size() != count.total()) {
            throw new BizException(400, "The answer has " + claims.size() + " claims; total must be "
                    + claims.size() + ".");
        }
        return count;
    }

    /** The texts of a case's stored claims; null when the judge gave none usable. */
    @Nullable
    private List<String> claims(EvalScoredCaseEntity scored) {
        if (scored.getClaims() == null) {
            return null;
        }
        List<String> texts = new ArrayList<>();
        read(scored.getClaims(), new TypeReference<JsonNode>() { }).forEach(claim -> texts.add(claim.path("text")
                .asText()));
        return texts;
    }

    private Map<UUID, List<EvalVerdictEntity>> verdictsByCase(UUID scoringId) {
        Map<UUID, List<EvalVerdictEntity>> byCase = new HashMap<>();
        for (EvalVerdictEntity verdict : scoringMapper.listVerdicts(scoringId, null)) {
            byCase.computeIfAbsent(verdict.getCaseId(), caseId -> new ArrayList<>()).add(verdict);
        }
        return byCase;
    }

    private void requireCompleted(UUID scoringId) {
        EvalScoringEntity scoring = find(scoringId);
        if (!EvalScoringVO.Status.COMPLETED.name().equals(scoring.getStatus())) {
            throw new BizException(409, "The scoring is " + scoring.getStatus().toLowerCase(Locale.ROOT)
                    + "; its report and results are read once it is completed.");
        }
    }

    @Override
    public EvalScoringVO startScoring(UUID runId) {
        EvalRunEntity run = runMapper.selectById(runId);
        if (run == null) {
            throw new BizException(404, "Evaluation run not found: " + runId);
        }
        if (!EvalRunVO.Kind.AGENTIC.name().equals(run.getKind())) {
            throw new BizException(409, "Only an Agentic run's answers can be scored; this is a "
                    + run.getKind().toLowerCase() + " run.");
        }
        if (!EvalRunVO.Status.COMPLETED.name().equals(run.getStatus())) {
            throw new BizException(409, "Only a completed run can be scored; this run is " + run.getStatus() + ".");
        }
        EvalRunAgentVO agent = agent(run);
        if (judge.model().equals(agent.model())) {
            throw new BizException(409, "The run's agent used " + agent.model() + ", the judge's model: a model does "
                    + "not judge its own answers. Set thinkxecai.evaluation.judge-model to another chat model.");
        }
        Set<UUID> supportKbs = supportKbs(run);
        AtomicReference<AnswerScorer.Plan> chosen = new AtomicReference<>();
        UUID scoringId = work.start(BackgroundWork.Kind.SCORING, ALREADY_RUNNING, this::stillRunning, () -> {
            failInterrupted();
            EvalScoringEntity scoring = EvalScoringEntity.builder()
                    .runId(runId).judgeModel(judge.model()).promptVersion(JudgePrompts.VERSION)
                    .supportKbs(supportKbs == null ? null : json(supportKbs))
                    .casesTotal(scoringMapper.countCasesToScore(runId))
                    .build();
            scoringMapper.insertRunning(scoring);
            chosen.set(plan(scoring.getId(), run, agent, supportKbs));
            return scoring.getId();
        });
        return launch(scoringId, chosen.get());
    }

    @Override
    public EvalScoringVO stopScoring(UUID scoringId) {
        EvalScoringEntity scoring = find(scoringId);
        work.requestStop(scoringId);
        return toVO(scoring);
    }

    @Override
    public EvalScoringVO resumeScoring(UUID scoringId) {
        EvalScoringEntity found = find(scoringId);
        requireResumable(found);
        EvalRunEntity run = runMapper.selectById(found.getRunId());
        EvalRunAgentVO agent = agent(run);
        Set<UUID> supportKbs = found.getSupportKbs() == null ? null
                : read(found.getSupportKbs(), new TypeReference<LinkedHashSet<UUID>>() { });
        AtomicReference<AnswerScorer.Plan> chosen = new AtomicReference<>();
        UUID id = work.start(BackgroundWork.Kind.SCORING, ALREADY_RUNNING, this::stillRunning, () -> {
            // Read again under the lock: another request may have resumed it meanwhile.
            requireResumable(find(scoringId));
            failInterrupted();
            scoringMapper.resume(scoringId);
            chosen.set(plan(scoringId, run, agent, supportKbs));
            return scoringId;
        });
        return launch(id, chosen.get());
    }

    /** Hands the scoring to the run executor; answers RUNNING, however fast the worker finishes. */
    private EvalScoringVO launch(UUID scoringId, AnswerScorer.Plan plan) {
        EvalScoringVO accepted = toVO(find(scoringId));
        try {
            executor.execute(() -> {
                try {
                    scorer.run(plan, () -> work.stopRequested(scoringId));
                } finally {
                    work.finished(scoringId);
                }
            });
        } catch (RuntimeException e) {
            work.finished(scoringId);
            scoringMapper.fail(scoringId, "Failed while starting: the scoring could not be scheduled.");
            throw e;
        }
        return accepted;
    }

    private void requireResumable(EvalScoringEntity scoring) {
        String status = scoring.getStatus();
        if (EvalScoringVO.Status.COMPLETED.name().equals(status)) {
            throw new BizException(409, "The scoring is completed; there is nothing left to score.");
        }
        if (EvalScoringVO.Status.RUNNING.name().equals(status)) {
            throw new BizException(409, ALREADY_RUNNING);
        }
        if (!judge.model().equals(scoring.getJudgeModel())) {
            throw new BizException(409, "The scoring was judged by " + scoring.getJudgeModel() + ", and the judge is "
                    + "now " + judge.model() + "; start a new scoring instead.");
        }
        if (JudgePrompts.VERSION != scoring.getPromptVersion()) {
            throw new BizException(409, "The scoring used the judge's prompts of version " + scoring.getPromptVersion()
                    + ", and they are now of version " + JudgePrompts.VERSION + "; start a new scoring instead.");
        }
    }

    /** The RUNNING rows of runs and scorings that no backend runs any more: nothing is held here when this is asked. */
    private void failInterrupted() {
        for (EvalRunEntity stale : runMapper.listRunning()) {
            runMapper.fail(stale.getId(), RUN_INTERRUPTED);
        }
        for (EvalScoringEntity stale : scoringMapper.listRunning()) {
            scoringMapper.fail(stale.getId(), SCORING_INTERRUPTED);
        }
    }

    private AnswerScorer.Plan plan(UUID scoringId, EvalRunEntity run, EvalRunAgentVO agent,
                                   @Nullable Set<UUID> supportKbs) {
        Map<UUID, String> searchTools = new LinkedHashMap<>();
        for (EvalDatasetKbEntity kb : datasetMapper.listKbs(run.getDatasetId())) {
            searchTools.put(kb.getKbId(), kb.getToolName());
        }
        List<DataTool> tools = packs.list().stream()
                .filter(pack -> agent.toolPacks().contains(pack.name()))
                .flatMap(pack -> pack.tools().stream())
                .toList();
        return new AnswerScorer.Plan(scoringId, run.getId(), searchTools, supportKbs, tools);
    }

    /** The support cases' knowledge bases in the run's dataset; null when the setting is empty. */
    @Nullable
    private Set<UUID> supportKbs(EvalRunEntity run) {
        if (supportCorpus.isEmpty()) {
            return null;
        }
        Set<UUID> kbs = new LinkedHashSet<>();
        for (EvalDatasetKbEntity kb : datasetMapper.listKbs(run.getDatasetId())) {
            if (kb.getCorpus().equals(supportCorpus)) {
                kbs.add(kb.getKbId());
            }
        }
        if (kbs.isEmpty()) {
            throw new BizException(400, SUPPORT_CORPUS + " names no corpus of the run's dataset; correct it, or leave "
                    + "it empty to score without the support-case flag.");
        }
        return kbs;
    }

    private EvalRunAgentVO agent(EvalRunEntity run) {
        return read(run.getAgent(), new TypeReference<EvalRunAgentVO>() { });
    }

    private EvalScoringEntity find(UUID scoringId) {
        EvalScoringEntity scoring = scoringMapper.selectById(scoringId);
        if (scoring == null) {
            throw new BizException(404, "Scoring not found: " + scoringId);
        }
        return scoring;
    }

    /** True while the scoring is still RUNNING; a finished row counts as not running, even before its worker ends. */
    private boolean stillRunning(UUID scoringId) {
        EvalScoringEntity scoring = scoringMapper.selectById(scoringId);
        return scoring != null && EvalScoringVO.Status.RUNNING.name().equals(scoring.getStatus());
    }

    /** The scoring as the API gives it. */
    public static EvalScoringVO toVO(EvalScoringEntity scoring) {
        return EvalScoringVO.builder()
                .id(scoring.getId().toString())
                .runId(scoring.getRunId().toString())
                .judgeModel(scoring.getJudgeModel())
                .promptVersion(scoring.getPromptVersion())
                .supportCorpusSet(scoring.getSupportKbs() != null)
                .status(EvalScoringVO.Status.valueOf(scoring.getStatus()))
                .reason(scoring.getReason())
                .casesTotal(scoring.getCasesTotal())
                .casesDone(scoring.getCasesDone())
                .judgeCalls(scoring.getJudgeCalls())
                .judgeTokens(scoring.getJudgeTokens())
                .startedAt(scoring.getStartedAt())
                .finishedAt(scoring.getFinishedAt())
                .build();
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T read(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored JSON could not be read", e);
        }
    }

}
