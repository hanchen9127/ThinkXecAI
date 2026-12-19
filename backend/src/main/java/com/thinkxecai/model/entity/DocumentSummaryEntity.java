package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A document as the knowledge tools list it (not a table): its ids, name, front matter as raw JSONB text (null
 * without one), and how many sections it has.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DocumentSummaryEntity {

    private UUID id;
    private UUID kbId;
    private String name;
    private String sourceMetadata;
    private int sectionCount;

}
