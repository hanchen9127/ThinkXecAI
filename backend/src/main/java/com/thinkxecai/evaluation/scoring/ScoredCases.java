package com.thinkxecai.evaluation.scoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalScoredCaseEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.ShareVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.StatementVO;
import jakarta.annotation.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Reads a scored case from its stored row and verdicts (ADR 099), and gives it as the API does. */
public class ScoredCases {

    private static final int DECIMALS = 4;

    private final ObjectMapper objectMapper;

    public ScoredCases(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** The case as it reads now; {@code verdicts} are the case's own. */
    public ScoredCase of(EvalScoredCaseEntity row, List<EvalVerdictEntity> verdicts) {
        return new ScoredCase(row.getExternalId(), row.getQuestionType(), row.getAnswered(),
                holds(verdicts, EvalVerdictEntity.Kind.REQUIRED), holds(verdicts, EvalVerdictEntity.Kind.FORBIDDEN),
                count(row.getFaithfulness()), count(row.getRelevancy()), count(row.getToolsUsed()),
                read(row.getSteps(), Trajectory.Steps.class), count(row.getCallsWasted()), row.getOnlySupportCases(),
                verdicts.stream().anyMatch(verdict -> verdict.getVerdict() == null));
    }

    /** The case as the API gives it; {@code verdicts} are the case's own. */
    public EvalScoredCaseVO vo(EvalScoredCaseEntity row, List<EvalVerdictEntity> verdicts) {
        ScoredCase scored = of(row, verdicts);
        List<StatementVO> statements = new ArrayList<>();
        for (EvalVerdictEntity.Kind kind : List.of(EvalVerdictEntity.Kind.REQUIRED, EvalVerdictEntity.Kind.FORBIDDEN)) {
            for (EvalVerdictEntity verdict : ofKind(verdicts, kind)) {
                statements.add(new StatementVO(kind.name(), verdict.getPosition(), holds(verdict),
                        verdict.getReason(), verdict.getDecidedBy()));
            }
        }
        return new EvalScoredCaseVO(row.getCaseId().toString(), row.getExternalId(),
                QuestionType.valueOf(row.getQuestionType()), scored.answered(), scored.passes(), scored.waits(),
                statements, share(scored.faithfulness()), share(scored.relevancy()), share(scored.tools()),
                share(scored.stepsCount()), share(scored.calls()), scored.onlySupportCases());
    }

    /** {@code value} to 4 decimals, as every share and mean of a scoring is given. */
    public static double rounded(double value) {
        return BigDecimal.valueOf(value).setScale(DECIMALS, RoundingMode.HALF_UP).doubleValue();
    }

    @Nullable
    private static ShareVO share(@Nullable Count count) {
        if (count == null) {
            return null;
        }
        Double share = count.share();
        return new ShareVO(count.counted(), count.total(), share == null ? null : rounded(share));
    }

    private List<Boolean> holds(List<EvalVerdictEntity> verdicts, EvalVerdictEntity.Kind kind) {
        List<EvalVerdictEntity> ofKind = ofKind(verdicts, kind);
        Boolean[] holds = new Boolean[ofKind.size()];
        for (EvalVerdictEntity verdict : ofKind) {
            holds[verdict.getPosition()] = holds(verdict);
        }
        return Arrays.asList(holds);
    }

    private static List<EvalVerdictEntity> ofKind(List<EvalVerdictEntity> verdicts, EvalVerdictEntity.Kind kind) {
        return verdicts.stream().filter(verdict -> verdict.getKind().equals(kind.name())).toList();
    }

    /** A statement's settled verdict; null while it waits. */
    @Nullable
    private Boolean holds(EvalVerdictEntity verdict) {
        if (verdict.getVerdict() == null) {
            return null;
        }
        JsonNode holds = read(verdict.getVerdict(), JsonNode.class).path("holds");
        if (!holds.isBoolean()) {
            throw new IllegalStateException("A stored statement verdict has no holds");
        }
        return holds.booleanValue();
    }

    @Nullable
    private Count count(@Nullable String json) {
        return json == null ? null : read(json, Count.class);
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored JSON could not be read", e);
        }
    }

}
