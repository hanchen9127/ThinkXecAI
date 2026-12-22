package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Mirrors the eval_scoring table (V20, ADR 099): one scoring of a completed Agentic run, with its judge, its prompts'
 * version and the support cases' knowledge bases it reads ({@code supportKbs}, raw JSON text, null when none was set).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(toBuilder = true)
public class EvalScoringEntity {

    private UUID id;
    private UUID runId;
    private String judgeModel;
    private Integer promptVersion;
    private String supportKbs;
    private String status;
    private String reason;
    private Integer casesTotal;
    private Integer casesDone;
    private Integer judgeCalls;
    private Long judgeTokens;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;

}
