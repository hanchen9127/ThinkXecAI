package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Mirrors the eval_run table (V10, ADR 079). JSONB columns are kept as raw JSON text: {@code strategies} and
 * {@code kValues} are arrays, {@code filters} is {@code {questionTypes, splits, difficulties}},
 * {@code strategySettings} (V13, ADR 089) is {@code {"<strategy>": {"<setting>": number}}}, null on earlier runs.
 * {@code kind} is RETRIEVAL or AGENT (V21, ADR 100); {@code agentId} and {@code agent} (V19, ADR 097) are set for AGENT only.
 * {@code embeddingIdentity} and {@code kbChunkCounts} are null until the worker has read them.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalRunEntity {

    private UUID id;
    private UUID datasetId;
    private String releaseId;
    private String manifestSha256;
    private String kind;
    private UUID agentId;
    private String agent;
    /** How many times each case is asked (V21, ADR 100); 1 for a retrieval run. */
    @Builder.Default
    private Integer repeats = 1;
    private String strategies;
    private String strategySettings;
    private String kValues;
    private String filters;
    private String embeddingIdentity;
    private String kbChunkCounts;
    private String status;
    private String reason;
    private Integer casesTotal;
    private Integer casesDone;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;

}
