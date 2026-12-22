package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Mirrors the eval_answer_score table (V20, ADR 099): one scored case. JSONB columns are raw JSON text: counts are
 * {@code {"counted", "total"}}, {@code steps} is {@code {"completed", "total", "concludes"}}, and {@code claims} an
 * array of {@code {text, relevant, supported}}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalAnswerScoreEntity {

    private UUID scoringId;
    private UUID caseId;
    /** Which repeat of the case, from 1 (V21, ADR 100); stored rows are 1. */
    @Builder.Default
    private Integer repeat = 1;
    private Boolean answered;
    private String judgedBy;
    private String claims;
    private String faithfulness;
    private String relevancy;
    private String toolsUsed;
    private String steps;
    private String callsWasted;
    private Boolean onlySupportCases;

}
