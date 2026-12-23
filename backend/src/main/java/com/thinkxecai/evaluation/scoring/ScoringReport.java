package com.thinkxecai.evaluation.scoring;

import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.vo.EvalScoringReportVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.DifficultyFiguresVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.FiguresVO;
import com.thinkxecai.model.vo.EvalScoringReportVO.QuestionTypeFiguresVO;
import jakarta.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * A scoring's figures from its cases as they read now (ADR 099). A mean is of each case's share, over the cases that
 * have one, so a case that waits is in no mean of what it waits for. Each is rounded once, at the end.
 */
public final class ScoringReport {

    private ScoringReport() {
    }

    /** Over all cases, for each question type that has cases, in the enum's order, and for each difficulty. */
    public static EvalScoringReportVO of(String scoringId, List<ScoredCase> cases) {
        List<QuestionTypeFiguresVO> byType = new ArrayList<>();
        for (QuestionType type : QuestionType.values()) {
            List<ScoredCase> ofType = cases.stream().filter(scored -> scored.questionType().equals(type.name()))
                    .toList();
            if (!ofType.isEmpty()) {
                byType.add(new QuestionTypeFiguresVO(type, figures(ofType)));
            }
        }
        List<DifficultyFiguresVO> byDifficulty = new ArrayList<>();
        cases.stream().map(ScoredCase::difficulty).distinct().sorted().forEach(difficulty -> byDifficulty.add(
                new DifficultyFiguresVO(difficulty, figures(cases.stream()
                        .filter(scored -> scored.difficulty() == difficulty).toList()))));
        return new EvalScoringReportVO(scoringId, figures(cases), byType, byDifficulty);
    }

    /** The figures of {@code cases} alone; a comparison gives them for the cases its scorings share. */
    public static FiguresVO figures(List<ScoredCase> cases) {
        int answered = (int) cases.stream().filter(ScoredCase::answered).count();
        int passed = (int) cases.stream().filter(scored -> Boolean.TRUE.equals(scored.passes())).count();
        int waiting = (int) cases.stream().filter(ScoredCase::undecided).count();
        int judged = answered - waiting;
        List<ScoredCase> measured = cases.stream()
                .filter(scored -> scored.answered() && scored.onlySupportCases() != null).toList();
        return new FiguresVO(cases.size(), answered, cases.size() - answered, judged, passed, waiting,
                ratio(passed, judged), ratio(passed, cases.size()),
                mean(cases, ScoredCase::faithfulness), mean(cases, ScoredCase::relevancy),
                mean(cases, ScoredCase::tools), mean(cases, ScoredCase::stepsCount), mean(cases, ScoredCase::calls),
                ratio((int) measured.stream().filter(scored -> scored.onlySupportCases()).count(), measured.size()),
                overlapAgreement(cases));
    }

    /** Pooled over the statements, not a mean of each case's share: a case with more statements weighs more. */
    @Nullable
    private static Double overlapAgreement(List<ScoredCase> cases) {
        List<Count> counts = cases.stream().filter(ScoredCase::answered).map(ScoredCase::overlap)
                .filter(Objects::nonNull).toList();
        return ratio(counts.stream().mapToInt(Count::counted).sum(), counts.stream().mapToInt(Count::total).sum());
    }

    @Nullable
    private static Double ratio(int part, int whole) {
        return whole == 0 ? null : ScoredCases.rounded((double) part / whole);
    }

    @Nullable
    private static Double mean(List<ScoredCase> cases, Function<ScoredCase, Count> count) {
        List<Double> shares = cases.stream().map(count).filter(Objects::nonNull).map(Count::share)
                .filter(Objects::nonNull).toList();
        if (shares.isEmpty()) {
            return null;
        }
        return ScoredCases.rounded(shares.stream().mapToDouble(Double::doubleValue).sum() / shares.size());
    }

}
