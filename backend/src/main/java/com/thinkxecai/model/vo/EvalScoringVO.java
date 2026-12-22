package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * A scoring of a completed Agentic run's answers as the API gives it (ADR 099): its status and counts. It scores by
 * rule; its answers are judged outside the application.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalScoringVO {

    /**
     * RUNNING until it ends as COMPLETED, FAILED, or STOPPED; a FAILED or STOPPED one may be resumed. COMPLETED once
     * every case is scored by rule, while its answers may still wait for their judges.
     */
    public enum Status { RUNNING, COMPLETED, FAILED, STOPPED }

    private String id;
    private String runId;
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
    /** UTC, without offset (ADR 034). */
    private LocalDateTime startedAt;
    /** UTC, without offset; null while RUNNING. */
    @Nullable
    private LocalDateTime finishedAt;

}
