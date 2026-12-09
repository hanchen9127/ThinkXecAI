package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** A dataset row with its case counts by alignment; not a table. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvalDatasetSummaryEntity {

    private UUID id;
    private String name;
    private String source;
    private String releaseId;
    private String manifestSha256;
    private LocalDateTime createdAt;
    private Integer cases;
    private Integer alignedCases;
    private Integer partialCases;

}
