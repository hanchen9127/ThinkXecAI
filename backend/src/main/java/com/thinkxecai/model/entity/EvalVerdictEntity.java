package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Mirrors the eval_verdict table (V20, ADR 099): one verdict of a scored case. {@code verdict} is raw JSON text,
 * {@code {"holds"}} for a statement and {@code {"counted", "total"}} for a score, and null while it waits.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalVerdictEntity {

    public enum Kind { REQUIRED, FORBIDDEN, FAITHFULNESS, RELEVANCY }

    private UUID id;
    private UUID scoringId;
    private UUID caseId;
    private String kind;
    private Integer position;
    private Boolean judgeVerdict;
    private String judgeReason;
    private Boolean overlap;
    private String verdict;
    private String reason;
    private String decidedBy;

}
