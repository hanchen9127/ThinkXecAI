package com.thinkxecai.model.vo;

import com.thinkxecai.model.QuestionType;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * One case of a scoring as it reads now (ADR 099): its verdicts, settled or waiting, and its scores.
 *
 * @param passes           whether it passes; null without an answer, or while a verdict waits and none has failed it
 * @param waits            whether any of its verdicts or scores still waits for the second judge
 * @param statements       its required, then its forbidden statements, by position
 * @param faithfulness     supported of all claims; null without claims, or while it waits
 * @param relevancy        relevant of all claims; null without claims, or while it waits
 * @param steps            expected steps completed; null while the conclusion waits
 * @param onlySupportCases whether the answer rests only on support cases; null when it was not measured
 */
public record EvalScoredCaseVO(String caseId, String externalId, QuestionType questionType, boolean answered,
                               @Nullable Boolean passes, boolean waits, List<StatementVO> statements,
                               @Nullable ShareVO faithfulness, @Nullable ShareVO relevancy, ShareVO toolsUsed,
                               @Nullable ShareVO steps, ShareVO callsWasted, @Nullable Boolean onlySupportCases) {

    /**
     * A verdict on one statement.
     *
     * @param kind      REQUIRED or FORBIDDEN
     * @param holds     true when a required statement is supported or a forbidden one made; null while it waits
     * @param reason    why; null while it waits
     * @param decidedBy the judge model's name or the second judge's; null while it waits
     */
    public record StatementVO(String kind, int position, @Nullable Boolean holds, @Nullable String reason,
                              @Nullable String decidedBy) {
    }

    /**
     * Some of a whole, with its share.
     *
     * @param share counted of total, to 4 decimals; null over nothing
     */
    public record ShareVO(int counted, int total, @Nullable Double share) {
    }

}
