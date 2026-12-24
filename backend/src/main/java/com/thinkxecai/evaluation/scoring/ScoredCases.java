package com.thinkxecai.evaluation.scoring;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.model.QuestionType;
import com.thinkxecai.model.entity.EvalScoredCaseEntity;
import com.thinkxecai.model.entity.EvalVerdictEntity;
import com.thinkxecai.model.vo.EvalScoredCaseVO;
import com.thinkxecai.model.vo.EvalScoredCaseVO.ClaimVO;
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
                row.getSteps() == null ? null : read(row.getSteps(), Trajectory.Steps.class),
                count(row.getCallsWasted()), row.getOnlySupportCases(),
                row.getAnswered() && (row.getJudgedBy() == null
                        || verdicts.stream().anyMatch(verdict -> verdict.getVerdict() == null)),
                row.getDifficulty(), overlap(verdicts));
    }

    /**
     * Of the required statements that are settled, how many word overlap got right: the final verdict is the
     * judge's, or the second judge's when they disputed. Every required verdict has a word-overlap value (V20 checks
     * it), so only the settled ones are chosen. Null when the case has none such.
     */
    @Nullable
    private static Count overlap(List<EvalVerdictEntity> verdicts) {
        List<EvalVerdictEntity> settled = ofKind(verdicts, EvalVerdictEntity.Kind.REQUIRED).stream()
                .filter(verdict -> verdict.getVerdict() != null).toList();
        if (settled.isEmpty()) {
            return null;
        }
        int agreed = (int) settled.stream().filter(verdict -> verdict.getOverlap().equals(verdict.getVerdict()))
                .count();
        return new Count(agreed, settled.size());
    }

    /** The case as the API gives it; {@code verdicts} are the case's own. */
    public EvalScoredCaseVO vo(EvalScoredCaseEntity row, List<EvalVerdictEntity> verdicts) {
        ScoredCase scored = of(row, verdicts);
        List<StatementVO> statements = new ArrayList<>();
        for (EvalVerdictEntity.Kind kind : List.of(EvalVerdictEntity.Kind.REQUIRED, EvalVerdictEntity.Kind.FORBIDDEN)) {
            List<String> texts = texts(kind == EvalVerdictEntity.Kind.REQUIRED ? row.getRequiredAssertions()
                    : row.getNegativeAssertions());
            for (EvalVerdictEntity verdict : ofKind(verdicts, kind)) {
                statements.add(new StatementVO(kind.name(), verdict.getPosition(), texts.get(verdict.getPosition()),
                        holds(verdict), verdict.getReason(), verdict.getDecidedBy()));
            }
        }
        List<ClaimVO> claims = row.getClaims() == null ? null
                : read(row.getClaims(), new TypeReference<List<ClaimVO>>() { });
        return new EvalScoredCaseVO(row.getCaseId().toString(), row.getExternalId(), row.getQuestion(),
                QuestionType.valueOf(row.getQuestionType()), scored.answered(), scored.passes(), scored.waits(),
                row.getJudgedBy(), statements, claims, share(scored.faithfulness()), share(scored.relevancy()),
                share(scored.tools()), share(scored.stepsCount()), share(scored.calls()), scored.onlySupportCases());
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

    /** A statement's settled verdict; null until judged, or while it waits. */
    @Nullable
    private static Boolean holds(EvalVerdictEntity verdict) {
        return verdict.getVerdict();
    }

    @Nullable
    private Count count(@Nullable String json) {
        return json == null ? null : read(json, Count.class);
    }

    /** A case's stored list of statements: strings as they are, objects by their {@code text}. */
    private List<String> texts(@Nullable String json) {
        List<String> texts = new ArrayList<>();
        for (JsonNode entry : read(json == null ? "[]" : json, JsonNode.class)) {
            texts.add(entry.isTextual() ? entry.asText() : entry.path("text").asText());
        }
        return texts;
    }

    private <T> T read(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored JSON could not be read", e);
        }
    }

    private <T> T read(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored JSON could not be read", e);
        }
    }

}
