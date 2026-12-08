package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** A knowledge base of a dataset with its name and number of chunks (not a table), as a run records them. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class KbChunkCountEntity {

    private UUID kbId;
    private String kbName;
    private Integer chunks;

}
