package com.thinkxecai.model.entity;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

/** The run started last, with its dataset's name and its stored agent as JSON (not a table; ADR 105). */
@Data
public class OverviewRunEntity {

    private UUID id;
    private UUID datasetId;
    private String datasetName;
    private String kind;
    private String agent;
    private String status;
    private Integer casesDone;
    private Integer casesTotal;
    private LocalDateTime startedAt;

}
