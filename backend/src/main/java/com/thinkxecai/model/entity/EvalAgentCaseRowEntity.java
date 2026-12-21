package com.thinkxecai.model.entity;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** One stored Agentic case with the case fields the report and the per-case list show (not a table). */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class EvalAgentCaseRowEntity extends EvalAgentCaseEntity {

    private String externalId;
    private String question;
    private String questionType;
    private Integer difficulty;
    private String split;

}
