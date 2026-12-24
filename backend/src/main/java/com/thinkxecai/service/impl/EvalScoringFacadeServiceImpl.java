package com.thinkxecai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.datatool.DataTool;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.evaluation.scoring.AnswerScorer;
import com.thinkxecai.evaluation.scoring.Count;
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
import com.thinkxecai.model.vo.EvalScoringExportVO;
import com.thinkxecai.model.vo.EvalScoringExportVO.ExportedCaseVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;
import com.thinkxecai.rag.mode.AgenticRag;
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
 * compute pass, shares and means from the stored verdicts. Judges outside the application judge each answer once,
 * and a second judge settles a statement judged against word overlap.
 */
@Service
public class EvalScoringFacadeServiceImpl implements EvalScoringFacadeService {

    /** The setting that names the support cases' corpus, named when it is wrong. */
    static final String SUPPORT_CORPUS = "THINKXECAI_SUPPORT_CORPUS";

    static final String RUN_INTERRUPTED = "Interrupted: the backend stopped while the run ran.";
    static final String SCORING_INTERRUPTED = "Interrupted: the backend stopped while the scoring ran.";
    private static final String ALREADY_RUNNING = "An answer scoring is already running.";
    private static final String SETTLED = "The statement is already settled; its verdict is final.";
    private static final String JUDGED = "The answer is already judged; its judgement is final.";
    private static final String ANSWER = "ANSWER";

    private final Executor executor;
    private final BackgroundWork work;
    private final AnswerScorer scorer;
    private final EvalScoringMapper scoringMapper;
    private final EvalRunMapper runMapper;
    private final EvalDatasetMapper datasetMapper;
    private final DataToolPackRegistry packs;
    private final ObjectMapper objectMapper;
    private final String supportCorpus;
    private final ScoredCases scoredCases;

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
    public EvalScoringExportVO export(UUID scoringId) {
        requireCompleted(scoringId);
        if (!scoringMapper.listUnjudged(scoringId).isEmpty() || !scoringMapper.listDisputed(scoringId).isEmpty()) {
            throw new BizException(409, "The scoring still waits for a judge; it is exported once nothing waits.");
        }
        EvalScoringEntity scoring = find(scoringId);
        EvalRunEntity run = runMapper.selectById(scoring.getRunId());
        EvalRunAgentVO agent = agent(run);
        AnswerScorer.Plan plan = plan(scoringId, run, agent, null);
        Map<UUID, List<EvalVerdictEntity>> verdicts = verdictsByCase(scoringId);
        List<ExportedCaseVO> cases = new ArrayList<>();
        int leftOut = 0;
        for (EvalScoredCaseEntity row : scoringMapper.listScoredCases(scoringId)) {
            if (row.getJudgedBy() == null) {
                continue; // no answer, so never judged
            }
            AnswerScorer.Shown shown = scorer.show(plan, row.getCaseId());
            if (shown == null || shown.answer() == null) {
                leftOut++; // judged, but its session was deleted since, so its answer is gone
                continue;
            }
            EvalScoredCaseVO scored = scoredCases.vo(row, verdicts.getOrDefault(row.getCaseId(), List.of()));
            cases.add(new ExportedCaseVO(scored.caseId(), scored.externalId(), scored.questionType(),
                    row.getDifficulty(), shown.question(), shown.answer(), shown.toolResults(), scored.statements(),
                    scored.faithfulness(), scored.relevancy()));
        }
        return new EvalScoringExportVO(scoringId.toString(), run.getId().toString(), agent.ragMode(), cases,
                leftOut);
    }

    @Override
    public List<EvalWaitingItemVO> listWaiting(UUID scoringId) {
        EvalScoringEntity scoring = find(scoringId);
        List<EvalScoredCaseEntity> unjudged = scoringMapper.listUnjudged(scoringId);
        List<EvalVerdictEntity> disputed = scoringMapper.listDisputed(scoringId);
        if (unjudged.isEmpty() && disputed.isEmpty()) {
            return List.of();
        }
        AnswerScorer.Plan plan = plan(scoring);
        Map<UUID, AnswerScorer.Shown> shown = new HashMap<>();
        List<EvalWaitingItemVO> items = new ArrayList<>();
        for (EvalScoredCaseEntity scored : unjudged) {
            AnswerScorer.Shown of = shown.computeIfAbsent(scored.getCaseId(), caseId -> scorer.show(plan, caseId));
            if (of != null && of.answer() != null) { // else its case or session was deleted: nothing is left to judge
                items.add(new EvalWaitingItemVO(scored.getCaseId().toString(), ANSWER, of.question(), of.answer(),
                        of.required(), of.forbidden(), of.toolResults(), null));
            }
        }
        for (EvalVerdictEntity statement : disputed) {
            AnswerScorer.Shown of = shown.computeIfAbsent(statement.getCaseId(), caseId -> scorer.show(plan, caseId));
            if (of != null && of.answer() != null) {
                items.add(new EvalWaitingItemVO(statement.getId().toString(), statement.getKind(), of.question(),
                        of.answer(), null, null, null, of.required().get(statement.getPosition())));
            }
        }
        return items;
    }

    @Override
    @Transactional
    public EvalScoredCaseVO settle(UUID scoringId, UUID itemId, SettleVerdictRequest request) {
        EvalScoringEntity scoring = find(scoringId);
        String judgeName = text(request.getJudge(), "judge");
        EvalVerdictEntity statement = scoringMapper.selectVerdict(scoringId, itemId);
        UUID caseId;
        if (statement != null) {
            caseId = statement.getCaseId();
            settleDisputed(scoringId, statement, request, judgeName);
        } else {
            caseId = itemId;
            judge(scoring, itemId, request, judgeName);
        }
        return scoredCases.vo(scoringMapper.selectScoredCase(scoringId, caseId),
                scoringMapper.listVerdicts(scoringId, caseId));
    }

    /** The second judge's verdict on a statement judged against word overlap. */
    private void settleDisputed(UUID scoringId, EvalVerdictEntity statement, SettleVerdictRequest request,
                                String judgeName) {
        if (statement.getJudgeVerdict() == null) {
            throw new BizException(404, "Waiting item not found: " + statement.getId());
        }
        if (statement.getVerdict() != null) {
            throw new BizException(409, SETTLED);
        }
        if (request.getHolds() == null || request.getRequired() != null || request.getForbidden() != null
                || request.getClaims() != null) {
            throw new BizException(400, "A second verdict is holds and reason, without required, forbidden or "
                    + "claims.");
        }
        String reason = text(request.getReason(), "reason");
        EvalScoredCaseEntity scored = scoringMapper.selectScoredCase(scoringId, statement.getCaseId());
        if (judgeName.equalsIgnoreCase(scored.getJudgedBy())) {
            throw new BizException(400, "The second verdict must come from another judge than " + judgeName + ".");
        }
        if (scoringMapper.settle(statement.getId(), request.getHolds(), reason, judgeName) == 0) {
            throw new BizException(409, SETTLED);
        }
    }

    /**
     * The judge's judgement of an answer: a verdict on each statement, settled at once unless a required one disagrees
     * with word overlap, and the claims with their two counts.
     */
    private void judge(EvalScoringEntity scoring, UUID caseId, SettleVerdictRequest request, String judgeName) {
        EvalScoredCaseEntity scored = scoringMapper.selectScoredCase(scoring.getId(), caseId);
        if (scored == null || !scored.getAnswered()) {
            throw new BizException(404, "Waiting item not found: " + caseId);
        }
        if (scored.getJudgedBy() != null) {
            throw new BizException(409, JUDGED);
        }
        if (request.getHolds() != null || request.getReason() != null || request.getRequired() == null
                || request.getForbidden() == null || request.getClaims() == null) {
            throw new BizException(400, "A judgement of an answer is required, forbidden and claims, without holds or "
                    + "reason.");
        }
        List<EvalVerdictEntity> statements = scoringMapper.listVerdicts(scoring.getId(), caseId);
        List<EvalVerdictEntity> required = ofKind(statements, EvalVerdictEntity.Kind.REQUIRED);
        List<EvalVerdictEntity> forbidden = ofKind(statements, EvalVerdictEntity.Kind.FORBIDDEN);
        requireOnePerStatement("required", request.getRequired(), required.size());
        requireOnePerStatement("forbidden", request.getForbidden(), forbidden.size());
        List<SettleVerdictRequest.Claim> claims = request.getClaims();
        for (SettleVerdictRequest.Claim claim : claims) {
            if (claim == null || claim.getRelevant() == null || claim.getSupported() == null) {
                throw new BizException(400, "Each claim has text, relevant and supported.");
            }
            text(claim.getText(), "a claim's text");
        }
        AnswerScorer.Shown shown = scorer.show(plan(scoring), caseId);
        if (shown == null) {
            throw new BizException(404, "Waiting item not found: " + caseId);
        }
        if (shown.toolResults().isEmpty() && claims.stream().anyMatch(SettleVerdictRequest.Claim::getSupported)) {
            throw new BizException(400, "The session returned no tool result, so no claim is supported.");
        }
        List<Map<String, Object>> stored = new ArrayList<>();
        for (SettleVerdictRequest.Claim claim : claims) {
            stored.add(Map.of("text", claim.getText().strip(), "relevant", claim.getRelevant(),
                    "supported", claim.getSupported()));
        }
        Count faithfulness = claims.isEmpty() ? null
                : new Count((int) claims.stream().filter(SettleVerdictRequest.Claim::getSupported).count(),
                        claims.size());
        Count relevancy = claims.isEmpty() ? null
                : new Count((int) claims.stream().filter(SettleVerdictRequest.Claim::getRelevant).count(),
                        claims.size());
        if (scoringMapper.judge(scoring.getId(), caseId, judgeName, json(stored), json(faithfulness),
                json(relevancy)) == 0) {
            throw new BizException(409, JUDGED);
        }
        judgeStatements(required, request.getRequired(), judgeName);
        judgeStatements(forbidden, request.getForbidden(), judgeName);
    }

    private void judgeStatements(List<EvalVerdictEntity> statements, List<SettleVerdictRequest.Verdict> verdicts,
                                 String judgeName) {
        for (EvalVerdictEntity statement : statements) {
            SettleVerdictRequest.Verdict verdict = verdicts.get(statement.getPosition());
            boolean settled = statement.getOverlap() == null || statement.getOverlap().equals(verdict.getHolds());
            scoringMapper.judgeStatement(statement.getId(), verdict.getHolds(), verdict.getReason().strip(), settled,
                    judgeName);
        }
    }

    private static void requireOnePerStatement(String kind, List<SettleVerdictRequest.Verdict> verdicts, int count) {
        if (verdicts.size() != count) {
            throw new BizException(400, "The case has " + count + " " + kind + " statements; give one verdict for "
                    + "each, by position.");
        }
        for (SettleVerdictRequest.Verdict verdict : verdicts) {
            if (verdict == null || verdict.getHolds() == null) {
                throw new BizException(400, "Each " + kind + " verdict has holds and a reason.");
            }
            text(verdict.getReason(), "each " + kind + " verdict's reason");
        }
    }

    private static List<EvalVerdictEntity> ofKind(List<EvalVerdictEntity> statements, EvalVerdictEntity.Kind kind) {
        return statements.stream().filter(statement -> statement.getKind().equals(kind.name())).toList();
    }

    /** {@code value} stripped; 400 naming {@code what} when it is missing or blank. */
    private static String text(@Nullable String value, String what) {
        if (value == null || value.isBlank()) {
            throw new BizException(400, "The verdict needs " + what + ".");
        }
        return value.strip();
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
        if (!EvalRunVO.Kind.AGENT.name().equals(run.getKind())) {
            throw new BizException(409, "Only an agent run's answers can be scored; this is a "
                    + run.getKind().toLowerCase() + " run.");
        }
        if (!EvalRunVO.Status.COMPLETED.name().equals(run.getStatus())) {
            throw new BizException(409, "Only a completed run can be scored; this run is " + run.getStatus() + ".");
        }
        EvalRunAgentVO agent = agent(run);
        Set<UUID> supportKbs = supportKbs(run);
        AtomicReference<AnswerScorer.Plan> chosen = new AtomicReference<>();
        UUID scoringId = work.start(BackgroundWork.Kind.SCORING, ALREADY_RUNNING, this::stillRunning, () -> {
            failInterrupted();
            EvalScoringEntity scoring = EvalScoringEntity.builder()
                    .runId(runId)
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
        if (EvalScoringVO.Status.COMPLETED.name().equals(found.getStatus())) {
            requireResumable(found);
        }
        EvalRunEntity run = runMapper.selectById(found.getRunId());
        EvalRunAgentVO agent = agent(run);
        Set<UUID> supportKbs = found.getSupportKbs() == null ? null
                : read(found.getSupportKbs(), new TypeReference<LinkedHashSet<UUID>>() { });
        AtomicReference<AnswerScorer.Plan> chosen = new AtomicReference<>();
        UUID id = work.start(BackgroundWork.Kind.SCORING, ALREADY_RUNNING, this::stillRunning, () -> {
            // Under the lock nothing else runs, so a RUNNING row is one a restart left: fail it first. Read again,
            // since another request may have resumed it meanwhile.
            failInterrupted();
            requireResumable(find(scoringId));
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

    /** What a scoring's judges are shown reads: its run's knowledge bases and data tools. */
    private AnswerScorer.Plan plan(EvalScoringEntity scoring) {
        EvalRunEntity run = runMapper.selectById(scoring.getRunId());
        return plan(scoring.getId(), run, agent(run), null);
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
        return new AnswerScorer.Plan(scoringId, run.getId(), searchTools, supportKbs, tools,
                !AgenticRag.NAME.equals(agent.ragMode()));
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
        if (value == null) {
            return null;
        }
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
