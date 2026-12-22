package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Mirrors the eval_result table (V10, ADR 079): what one strategy retrieved for one case of a run. JSONB columns are
 * raw JSON text: {@code retrieved} and {@code relevant} are arrays of chunk ids, {@code metrics} is
 * {@code {"<k>": {"<metric>": value}}}, null when the case was not measured.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalResultEntity {

    private UUID runId;
    private UUID caseId;
    private String strategy;
    /** Which repeat of the case, from 1 (V21, ADR 100); stored rows are 1. */
    @Builder.Default
    private Integer repeat = 1;
    private String retrieved;
    private String relevant;
    private String metrics;

}
