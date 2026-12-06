package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** A benchmark import as the API gives it (ADR 077): its status, why it failed, and its report once completed. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BenchmarkImportVO {

    /** RUNNING until the import ends as COMPLETED or FAILED. */
    public enum Status { RUNNING, COMPLETED, FAILED }

    private String id;
    private String releaseId;
    /** Null until the import has found or created its dataset. */
    @Nullable
    private String datasetId;
    private Status status;
    /** FAILED only. */
    @Nullable
    private String reason;
    /** COMPLETED only. */
    @Nullable
    private BenchmarkImportReportVO report;
    /** UTC, without offset (ADR 034). */
    private LocalDateTime startedAt;
    /** UTC, without offset; null while RUNNING. */
    @Nullable
    private LocalDateTime finishedAt;

}
