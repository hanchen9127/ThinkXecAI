package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * One stored result of a run for one strategy, with the case fields the per-case list shows (not a table). JSONB
 * columns are raw JSON text, as in {@link EvalResultEntity}.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvalCaseResultRowEntity {

    private UUID caseId;
    private Integer repeat;
    private String externalId;
    private String question;
    private String questionType;
    private Integer difficulty;
    private String split;
    private String retrieved;
    private String relevant;
    private String metrics;

}
