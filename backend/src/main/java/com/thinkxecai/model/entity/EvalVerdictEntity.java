package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Mirrors the eval_verdict table (V20, ADR 099): one statement of an answered case. {@code judgeVerdict} is the
 * judge's, {@code verdict} the settled one: null until judged, and while a disagreement with word overlap waits for
 * the second judge.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalVerdictEntity {

    public enum Kind { REQUIRED, FORBIDDEN }

    private UUID id;
    private UUID scoringId;
    private UUID caseId;
    /** Which repeat of the case, from 1 (V21, ADR 100); stored rows are 1. */
    @Builder.Default
    private Integer repeat = 1;
    private String kind;
    private Integer position;
    private Boolean judgeVerdict;
    private String judgeReason;
    private Boolean overlap;
    private Boolean verdict;
    private String reason;
    private String decidedBy;

}
