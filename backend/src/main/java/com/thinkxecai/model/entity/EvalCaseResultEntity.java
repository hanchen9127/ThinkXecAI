package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * One result of a run with its case's external id and question type (not a table), as the report groups them.
 * JSONB columns are raw JSON text, as in {@link EvalResultEntity}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalCaseResultEntity {

    private UUID caseId;
    private Integer repeat;
    private String externalId;
    private String questionType;
    private String strategy;
    private String retrieved;
    private String relevant;
    private String metrics;

}
