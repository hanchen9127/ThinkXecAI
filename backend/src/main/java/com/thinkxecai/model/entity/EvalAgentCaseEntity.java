package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Mirrors the eval_agent_case table (V19, ADR 097): how the agent's run of one case went. JSONB columns are raw JSON
 * text: {@code recordsReturned} and {@code recordsRelevant} are arrays of record ids; {@code recordMetrics} and
 * {@code sectionMetrics} are {@code {"recall", "precision"}}, null when not measured, as for every FAILED case.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalAgentCaseEntity {

    private UUID runId;
    private UUID caseId;
    /** Which repeat of the case, from 1 (V21, ADR 100); stored rows are 1. */
    @Builder.Default
    private Integer repeat = 1;
    private UUID sessionId;
    private String outcome;
    private String reason;
    private Integer modelCalls;
    private Integer toolCalls;
    private Integer maxPromptTokens;
    private Integer totalTokens;
    private Integer toolResultChars;
    private String recordsReturned;
    private String recordsRelevant;
    private String recordMetrics;
    private String sectionMetrics;
    /** How many replies the simulated user gave (V21, ADR 100); 0 for a case asked once. */
    @Builder.Default
    private Integer turns = 0;

}
