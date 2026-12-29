package com.thinkxecai.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.common.JsonText;
import com.thinkxecai.evaluation.scoring.AnswerScorer;
import com.thinkxecai.evaluation.scoring.Count;
import com.thinkxecai.evaluation.scoring.ScoredCases;
import com.thinkxecai.evaluation.scoring.ScoringReport;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalRunMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.entity.EvalRunEntity;
import com.thinkxecai.model.entity.EvalScoredCaseEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import com.thinkxecai.model.request.SettleVerdictRequest;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoringExportVO;
import com.thinkxecai.model.vo.EvalScoringExportVO.ExportedCaseVO;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.model.vo.EvalWaitingItemVO;
import jakarta.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Reads a scoring's verdicts and settles them (ADR 099, ADR 107). Pass, shares and means are computed from the stored
 * verdicts. Judges outside the application judge each answer once, and a second judge settles a statement judged
 * against word overlap. Built by {@link EvalScoringFacadeServiceImpl}, which holds the transaction of a settle.
 */
final class EvalVerdictService {

    private static final String SETTLED = "The statement is already settled; its verdict is final.";
    private static final String JUDGED = "The answer is already judged; its judgement is final.";
    private static final String ANSWER = "ANSWER";

    private final AnswerScorer scorer;
    private final EvalScoringMapper scoringMapper;
    private final EvalRunMapper runMapper;
    private final ScoringPlans plans;
    private final ObjectMapper objectMapper;
    private final ScoredCases scoredCases;

    EvalVerdictService(AnswerScorer scorer, EvalScoringMapper scoringMapper, EvalRunMapper runMapper,
                       ScoringPlans plans, ObjectMapper objectMapper) {
        this.scorer = scorer;
        this.scoringMapper = scoringMapper;
        this.runMapper = runMapper;
        this.plans = plans;
        this.objectMapper = objectMapper;
        this.scoredCases = new ScoredCases(objectMapper);
    }

    EvalScoringReportVO getReport(UUID scoringId) {
        requireCompleted(scoringId);
        Map<UUID, List<EvalVerdictEntity>> verdicts = verdictsByCase(scoringId);
        return ScoringReport.of(scoringId.toString(), scoringMapper.listScoredCases(scoringId).stream()
                .map(row -> scoredCases.of(row, verdicts.getOrDefault(row.getCaseId(), List.of()))).toList());
    }

    List<EvalScoredCaseVO> listResults(UUID scoringId) {
        requireCompleted(scoringId);
        Map<UUID, List<EvalVerdictEntity>> verdicts = verdictsByCase(scoringId);
        return scoringMapper.listScoredCases(scoringId).stream()
                .map(row -> scoredCases.vo(row, verdicts.getOrDefault(row.getCaseId(), List.of()))).toList();
    }

    EvalScoringExportVO export(UUID scoringId) {
        requireCompleted(scoringId);
        if (!scoringMapper.listUnjudged(scoringId).isEmpty() || !scoringMapper.listDisputed(scoringId).isEmpty()) {
            throw new BizException(409, "The scoring still waits for a judge; it is exported once nothing waits.");
        }
        EvalScoringEntity scoring = plans.find(scoringId);
        EvalRunEntity run = runMapper.selectById(scoring.getRunId());
        EvalRunAgentVO agent = plans.agent(run);
        AnswerScorer.Plan plan = plans.plan(scoringId, run, agent, null);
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

    List<EvalWaitingItemVO> listWaiting(UUID scoringId) {
        EvalScoringEntity scoring = plans.find(scoringId);
        List<EvalScoredCaseEntity> unjudged = scoringMapper.listUnjudged(scoringId);
        List<EvalVerdictEntity> disputed = scoringMapper.listDisputed(scoringId);
        if (unjudged.isEmpty() && disputed.isEmpty()) {
            return List.of();
        }
        AnswerScorer.Plan plan = plans.plan(scoring);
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

    /** Runs inside the facade's transaction. */
    EvalScoredCaseVO settle(UUID scoringId, UUID itemId, SettleVerdictRequest request) {
        EvalScoringEntity scoring = plans.find(scoringId);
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
        AnswerScorer.Shown shown = scorer.show(plans.plan(scoring), caseId);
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
        EvalScoringEntity scoring = plans.find(scoringId);
        if (!EvalScoringVO.Status.COMPLETED.name().equals(scoring.getStatus())) {
            throw new BizException(409, "The scoring is " + scoring.getStatus().toLowerCase(Locale.ROOT)
                    + "; its report and results are read once it is completed.");
        }
    }

    /** {@code value} as JSON text; null stays null, so a column is left empty rather than holding JSON null. */
    @Nullable
    private String json(@Nullable Object value) {
        return JsonText.writeOrNull(objectMapper, value, null);
    }

}
