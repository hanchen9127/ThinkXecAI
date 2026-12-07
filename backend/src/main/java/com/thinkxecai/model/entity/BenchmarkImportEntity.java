package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** Mirrors the benchmark_import table (V8, ADR 077). {@code report} is raw JSON text, set once COMPLETED. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BenchmarkImportEntity {

    private UUID id;
    private String releaseId;
    private UUID datasetId;
    private String status;
    private String reason;
    private String report;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;

}
