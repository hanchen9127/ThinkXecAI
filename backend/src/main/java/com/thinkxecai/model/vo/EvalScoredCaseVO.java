package com.thinkxecai.model.vo;

import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * One case of a scoring as it reads now (ADR 099): its verdicts, settled or waiting, and its scores.
 *
 * @param passes           whether it passes; null without an answer, or while a verdict waits and none has failed it
 * @param waits            whether it waits for its judge, or a statement of it for the second judge
 * @param judgedBy         the name of the judge that judged its answer; null until judged, or without an answer
 * @param statements       its required, then its forbidden statements, by position
 * @param claims           what its judge found the answer claims; null until judged, or without an answer
 * @param faithfulness     supported of all claims; null until judged, or without claims
 * @param relevancy        relevant of all claims; null until judged, or without claims
 * @param toolsUsed        required tools used; null, with {@code steps} and {@code callsWasted}, for a Naive or
 *                         Hybrid case, whose trajectory is not measured
 * @param steps            expected steps completed; null while the conclusion waits
 * @param onlySupportCases whether the answer rests only on support cases; null when it was not measured
 */
public record EvalScoredCaseVO(String caseId, String externalId, String question, QuestionType questionType,
                               boolean answered, @Nullable Boolean passes, boolean waits, @Nullable String judgedBy,
                               List<StatementVO> statements, @Nullable List<ClaimVO> claims,
                               @Nullable ShareVO faithfulness, @Nullable ShareVO relevancy,
                               @Nullable ShareVO toolsUsed, @Nullable ShareVO steps, @Nullable ShareVO callsWasted,
                               @Nullable Boolean onlySupportCases) {

    /**
     * A verdict on one statement.
     *
     * @param kind      REQUIRED or FORBIDDEN
     * @param text      the statement, as the case states it
     * @param holds     true when a required statement is supported or a forbidden one made; null until judged, or
     *                  while it waits for the second judge
     * @param reason    why; null while {@code holds} is
     * @param decidedBy the judge's name or the second judge's; null while {@code holds} is
     */
    public record StatementVO(String kind, int position, String text, @Nullable Boolean holds,
                              @Nullable String reason, @Nullable String decidedBy) {
    }

    /** A claim the answer makes, as its judge found it: whether it is relevant to the question, and supported. */
    public record ClaimVO(String text, boolean relevant, boolean supported) {
    }

    /**
     * Some of a whole, with its share.
     *
     * @param share counted of total, to 4 decimals; null over nothing
     */
    public record ShareVO(int counted, int total, @Nullable Double share) {
    }

}
