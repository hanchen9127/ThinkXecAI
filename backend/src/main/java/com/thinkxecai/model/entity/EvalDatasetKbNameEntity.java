package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** A knowledge base of a dataset with its name; not a table. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class EvalDatasetKbNameEntity {

    private UUID datasetId;
    private UUID kbId;
    private String kbName;

}
