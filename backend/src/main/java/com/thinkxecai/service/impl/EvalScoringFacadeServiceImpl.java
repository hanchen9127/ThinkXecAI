package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.common.JsonText;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.evaluation.scoring.AnswerScorer;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalDatasetMapper;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoringExportVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;
import com.thinkxecai.service.EvalScoringFacadeService;
import jakarta.annotation.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Starts, stops and resumes scorings of completed Agentic runs (ADR 099). A scoring is a background job like a run
 * (ADR 079): {@link BackgroundWork} holds it, so no run, other scoring or import starts while it runs. A RUNNING run or
 * scoring row that is not the job held here was left by a backend that stopped, and is failed as interrupted.
 * {@link EvalVerdictService} reads and settles the verdicts, inside this facade's transaction (ADR 107).
 */
@Service
public class EvalScoringFacadeServiceImpl implements EvalScoringFacadeService {

    /** The setting that names the support cases' corpus, named when it is wrong. */
    static final String SUPPORT_CORPUS = "THINKXECAI_SUPPORT_CORPUS";

    static final String RUN_INTERRUPTED = "Interrupted: the backend stopped while the run ran.";
    static final String SCORING_INTERRUPTED = "Interrupted: the backend stopped while the scoring ran.";
    private static final String ALREADY_RUNNING = "An answer scoring is already running.";

    private final Executor executor;
    private final BackgroundWork work;
    private final AnswerScorer scorer;
    private final EvalScoringMapper scoringMapper;
    private final EvalRunMapper runMapper;
    private final ObjectMapper objectMapper;
    private final ScoringPlans plans;
    private final EvalVerdictService verdicts;

    public EvalScoringFacadeServiceImpl(@Qualifier("evalRunExecutor") Executor executor, BackgroundWork work,
                                        AnswerScorer scorer, EvalScoringMapper scoringMapper,
                                        EvalRunMapper runMapper, EvalDatasetMapper datasetMapper,
                                        DataToolPackRegistry packs, ObjectMapper objectMapper,
                                        @Value("${thinkxecai.evaluation.support-corpus:}") String supportCorpus) {
        this.executor = executor;
        this.work = work;
        this.scorer = scorer;
        this.scoringMapper = scoringMapper;
        this.runMapper = runMapper;
        this.objectMapper = objectMapper;
        this.plans = new ScoringPlans(scoringMapper, runMapper, datasetMapper, packs, objectMapper,
                supportCorpus == null ? "" : supportCorpus.strip());
        this.verdicts = new EvalVerdictService(scorer, scoringMapper, runMapper, plans, objectMapper);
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
        return toVO(plans.find(scoringId));
    }

    @Override
    public EvalScoringReportVO getReport(UUID scoringId) {
        return verdicts.getReport(scoringId);
    }

    @Override
    public List<EvalScoredCaseVO> listResults(UUID scoringId) {
        return verdicts.listResults(scoringId);
    }

    @Override
    public EvalScoringExportVO export(UUID scoringId) {
        return verdicts.export(scoringId);
    }

    @Override
    public List<EvalWaitingItemVO> listWaiting(UUID scoringId) {
        return verdicts.listWaiting(scoringId);
    }

    @Override
    @Transactional // here, not in EvalVerdictService: Spring wraps only the beans it builds
    public EvalScoredCaseVO settle(UUID scoringId, UUID itemId, SettleVerdictRequest request) {
        return verdicts.settle(scoringId, itemId, request);
    }

    @Override
    public EvalScoringVO startScoring(UUID runId) {
        EvalRunEntity run = runMapper.selectById(runId);
        if (run == null) {
            throw new BizException(404, "Evaluation run not found: " + runId);
        }
        if (!EvalRunVO.Kind.AGENT.name().equals(run.getKind())) {
            throw new BizException(409, "Only an agent run's answers can be scored; this is a "
                    + run.getKind().toLowerCase() + " run.");
        }
        if (!EvalRunVO.Status.COMPLETED.name().equals(run.getStatus())) {
            throw new BizException(409, "Only a completed run can be scored; this run is " + run.getStatus() + ".");
        }
        EvalRunAgentVO agent = plans.agent(run);
        Set<UUID> supportKbs = plans.supportKbs(run);
        AtomicReference<AnswerScorer.Plan> chosen = new AtomicReference<>();
        UUID scoringId = work.start(BackgroundWork.Kind.SCORING, ALREADY_RUNNING, this::stillRunning, () -> {
            failInterrupted();
            EvalScoringEntity scoring = EvalScoringEntity.builder()
                    .runId(runId)
                    .supportKbs(supportKbs == null ? null : json(supportKbs))
                    .casesTotal(scoringMapper.countCasesToScore(runId))
                    .build();
            scoringMapper.insertRunning(scoring);
            chosen.set(plans.plan(scoring.getId(), run, agent, supportKbs));
            return scoring.getId();
        });
        return launch(scoringId, chosen.get());
    }

    @Override
    public EvalScoringVO stopScoring(UUID scoringId) {
        EvalScoringEntity scoring = plans.find(scoringId);
        work.requestStop(scoringId);
        return toVO(scoring);
    }

    @Override
    public EvalScoringVO resumeScoring(UUID scoringId) {
        EvalScoringEntity found = plans.find(scoringId);
        if (EvalScoringVO.Status.COMPLETED.name().equals(found.getStatus())) {
            requireResumable(found);
        }
        EvalRunEntity run = runMapper.selectById(found.getRunId());
        EvalRunAgentVO agent = plans.agent(run);
        Set<UUID> supportKbs = found.getSupportKbs() == null ? null
                : read(found.getSupportKbs(), new TypeReference<LinkedHashSet<UUID>>() { });
        AtomicReference<AnswerScorer.Plan> chosen = new AtomicReference<>();
        UUID id = work.start(BackgroundWork.Kind.SCORING, ALREADY_RUNNING, this::stillRunning, () -> {
            // Under the lock nothing else runs, so a RUNNING row is one a restart left: fail it first. Read again,
            // since another request may have resumed it meanwhile.
            failInterrupted();
            requireResumable(plans.find(scoringId));
            scoringMapper.resume(scoringId);
            chosen.set(plans.plan(scoringId, run, agent, supportKbs));
            return scoringId;
        });
        return launch(id, chosen.get());
    }

    /** Hands the scoring to the run executor; answers RUNNING, however fast the worker finishes. */
    private EvalScoringVO launch(UUID scoringId, AnswerScorer.Plan plan) {
        EvalScoringVO accepted = toVO(plans.find(scoringId));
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
                .supportCorpusSet(scoring.getSupportKbs() != null)
                .status(EvalScoringVO.Status.valueOf(scoring.getStatus()))
                .reason(scoring.getReason())
                .casesTotal(scoring.getCasesTotal())
                .casesDone(scoring.getCasesDone())
                .startedAt(scoring.getStartedAt())
                .finishedAt(scoring.getFinishedAt())
                .build();
    }

    /** {@code value} as JSON text; null stays null, so a column is left empty rather than holding JSON null. */
    @Nullable
    private String json(@Nullable Object value) {
        return JsonText.writeOrNull(objectMapper, value, null);
    }

    private <T> T read(String json, TypeReference<T> type) {
        return JsonText.read(objectMapper, json, type, "Stored JSON could not be read");
    }

}
