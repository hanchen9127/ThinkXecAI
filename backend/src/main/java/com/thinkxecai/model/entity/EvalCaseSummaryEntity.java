package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** A case as a list shows it, with its numbers of document evidence pieces and of those aligned; not a table. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvalCaseSummaryEntity {

    private UUID id;
    private String externalId;
    private String question;
    private String questionType;
    private Integer difficulty;
    private String split;
    private String source;
    private String alignmentStatus;
    private Integer documentEvidence;
    private Integer alignedEvidence;

}
