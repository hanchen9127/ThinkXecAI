package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A scoring of a completed Agentic run's answers as the API gives it (ADR 099): its judge, its prompts' version, its
 * status and counts, and the judge's own calls and tokens, kept apart from the run's.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalScoringVO {

    /** RUNNING until it ends as COMPLETED, FAILED, or STOPPED; a FAILED or STOPPED one may be resumed. */
    public enum Status { RUNNING, COMPLETED, FAILED, STOPPED }

    private String id;
    private String runId;
    /** The chat model that judged. */
    private String judgeModel;
    /** The version of the judge's prompts. */
    private Integer promptVersion;
    /** Whether the support cases' corpus was known, so the support-case flag was measured. */
    private Boolean supportCorpusSet;
    private Status status;
    /** FAILED only. */
    @Nullable
    private String reason;
    /** The run's cases that did not fail. */
    private Integer casesTotal;
    /** The cases scored so far. */
    private Integer casesDone;
    /** The judge's model calls, retries included. */
    private Integer judgeCalls;
    /** Over those calls; null while none reported usage. */
    @Nullable
    private Long judgeTokens;
    /** UTC, without offset (ADR 034). */
    private LocalDateTime startedAt;
    /** UTC, without offset; null while RUNNING. */
    @Nullable
    private LocalDateTime finishedAt;

}
