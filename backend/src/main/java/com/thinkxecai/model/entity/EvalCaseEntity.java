package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Mirrors the eval_case table (V8, ADR 077) row-for-row; a BENCHMARK and a MANUAL case have the same fields. JSONB
 * columns are kept as raw JSON text here.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalCaseEntity {

    private UUID id;
    private UUID datasetId;
    private String externalId;
    private String question;
    private String questionType;
    private Integer difficulty;
    private String split;
    private OffsetDateTime asOf;
    private String apiVersionContext;
    private String referenceAnswer;
    private String requiredAssertions;
    private String negativeAssertions;
    private String expectedEvidence;
    private String requiredTools;
    private String expectedHops;
    private String forbiddenShortcuts;
    private String conversation;
    private String alignmentStatus;
    private String status;
    private String source;
    private String sourceRecord;
    private LocalDateTime createdAt;

}
