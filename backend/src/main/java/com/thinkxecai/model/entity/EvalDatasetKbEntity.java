package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Mirrors the eval_dataset_kb table (V8): the knowledge base a benchmark corpus was uploaded to, and its tool name. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EvalDatasetKbEntity {

    private UUID datasetId;
    private String corpus;
    private UUID kbId;
    private String toolName;

}
