package com.thinkxecai.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.evaluation.scoring.ScoredCase;
import com.thinkxecai.evaluation.scoring.ScoredCases;
import com.thinkxecai.evaluation.scoring.ScoringReport;
import com.thinkxecai.exception.BizException;
import com.thinkxecai.mapper.EvalAgentCaseMapper;
import com.thinkxecai.mapper.EvalScoringMapper;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalAgentCaseRowEntity;
import com.thinkxecai.model.entity.EvalScoredCaseEntity;
import com.thinkxecai.model.entity.EvalScoringEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import com.thinkxecai.model.vo.EvalComparisonVO;
import com.thinkxecai.model.vo.EvalComparisonVO.ComparedFiguresVO;
import com.thinkxecai.model.vo.EvalComparisonVO.ComparedScoringVO;
import com.thinkxecai.model.vo.EvalComparisonVO.DifficultyVO;
import com.thinkxecai.model.vo.EvalComparisonVO.QuestionTypeVO;
import com.thinkxecai.model.vo.EvalRunAgentVO;
import com.thinkxecai.model.vo.EvalRunVO;
import com.thinkxecai.model.vo.EvalScoringVO;
import com.thinkxecai.service.EvalComparisonService;
import com.thinkxecai.service.EvalRunFacadeService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Reads what the scorings and their runs stored and computes the figures with the reports' own code, on the shared
 * cases only; the scorings' and runs' own reports are unchanged.
 */
@Service
public class EvalComparisonServiceImpl implements EvalComparisonService {

    private final EvalScoringMapper scoringMapper;
    private final EvalAgentCaseMapper agentCaseMapper;
    private final EvalRunFacadeService runs;
    private final ScoredCases scoredCases;

    public EvalComparisonServiceImpl(EvalScoringMapper scoringMapper, EvalAgentCaseMapper agentCaseMapper,
                                     EvalRunFacadeService runs, ObjectMapper objectMapper) {
        this.scoringMapper = scoringMapper;
        this.agentCaseMapper = agentCaseMapper;
        this.runs = runs;
        this.scoredCases = new ScoredCases(objectMapper);
    }

    @Override
    public EvalComparisonVO compare(List<UUID> scoringIds) {
        List<UUID> ids = scoringIds == null ? List.of() : scoringIds;
        if (ids.size() < 2 || ids.size() > 3) {
            throw new BizException(400, "Compare two or three scorings.");
        }
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new BizException(400, "A scoring is named twice; compare different scorings.");
        }
        List<EvalScoringEntity> scorings = ids.stream().map(this::find).toList();
        for (EvalScoringEntity scoring : scorings) {
            if (!EvalScoringVO.Status.COMPLETED.name().equals(scoring.getStatus())) {
                throw new BizException(409, "The scoring " + scoring.getId() + " is "
                        + scoring.getStatus().toLowerCase(Locale.ROOT) + "; only completed scorings are compared.");
            }
        }
        if (scorings.stream().map(EvalScoringEntity::getRunId).distinct().count() != scorings.size()) {
            throw new BizException(400, "Two scorings are of one run; compare scorings of different runs.");
        }
        List<EvalRunVO> scoredRuns = scorings.stream().map(scoring -> runs.getRun(scoring.getRunId())).toList();
        if (scoredRuns.stream().map(EvalRunVO::getDatasetId).distinct().count() != 1) {
            throw new BizException(400, "The scorings are of runs on different datasets; compare one dataset's.");
        }
        List<List<EvalScoredCaseEntity>> rows = ids.stream().map(scoringMapper::listScoredCases).toList();
        Set<UUID> shared = new LinkedHashSet<>(rows.get(0).stream().map(EvalScoredCaseEntity::getCaseId).toList());
        rows.forEach(each -> shared.retainAll(each.stream().map(EvalScoredCaseEntity::getCaseId).toList()));
        if (shared.isEmpty()) {
            throw new BizException(400, "The scorings share no scored case.");
        }
        List<ComparedScoringVO> compared = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            compared.add(compared(scorings.get(i), scoredRuns.get(i), rows.get(i), shared));
        }
        return new EvalComparisonVO(scoredRuns.get(0).getDatasetId(), shared.size(), compared);
    }

    private ComparedScoringVO compared(EvalScoringEntity scoring, EvalRunVO run, List<EvalScoredCaseEntity> rows,
                                       Set<UUID> shared) {
        Map<UUID, List<EvalVerdictEntity>> verdicts = new HashMap<>();
        for (EvalVerdictEntity verdict : scoringMapper.listVerdicts(scoring.getId(), null)) {
            verdicts.computeIfAbsent(verdict.getCaseId(), caseId -> new ArrayList<>()).add(verdict);
        }
        List<Case> cases = new ArrayList<>();
        Map<UUID, EvalAgentCaseRowEntity> agentCases = new HashMap<>();
        agentCaseMapper.listByRunId(scoring.getRunId()).forEach(row -> agentCases.put(row.getCaseId(), row));
        for (EvalScoredCaseEntity row : rows) {
            if (shared.contains(row.getCaseId())) {
                cases.add(new Case(scoredCases.of(row, verdicts.getOrDefault(row.getCaseId(), List.of())),
                        agentCases.get(row.getCaseId())));
            }
        }
        List<QuestionTypeVO> byType = new ArrayList<>();
        for (QuestionType type : QuestionType.values()) {
            List<Case> ofType = cases.stream().filter(each -> each.scored().questionType().equals(type.name()))
                    .toList();
            if (!ofType.isEmpty()) {
                byType.add(new QuestionTypeVO(type, figures(ofType, each -> true)));
            }
        }
        List<DifficultyVO> byDifficulty = cases.stream().map(each -> each.scored().difficulty()).distinct().sorted()
                .map(difficulty -> new DifficultyVO(difficulty,
                        figures(cases, each -> each.scored().difficulty() == difficulty)))
                .toList();
        EvalRunAgentVO agent = run.getAgent();
        return new ComparedScoringVO(scoring.getId().toString(), run.getId(), agent.name(), agent.ragMode(),
                agent.model(), figures(cases, each -> true), byType, byDifficulty);
    }

    private static ComparedFiguresVO figures(List<Case> cases, Predicate<Case> keep) {
        List<Case> kept = cases.stream().filter(keep).toList();
        return new ComparedFiguresVO(AgenticReport.figures(kept.stream().map(Case::agentCase).toList()),
                ScoringReport.figures(kept.stream().map(Case::scored).toList()));
    }

    private EvalScoringEntity find(UUID scoringId) {
        EvalScoringEntity scoring = scoringMapper.selectById(scoringId);
        if (scoring == null) {
            throw new BizException(404, "Scoring not found: " + scoringId);
        }
        return scoring;
    }

    /** A shared case as the scoring and its run stored it. */
    private record Case(ScoredCase scored, EvalAgentCaseRowEntity agentCase) {
    }

}
