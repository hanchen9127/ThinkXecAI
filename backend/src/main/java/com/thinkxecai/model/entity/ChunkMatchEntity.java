package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One row of a similarity search (not a table): a chunk with the names of its document and knowledge base and
 * the document's metadata (null where its front matter has no such key), without its embedding, which retrieval
 * does not need.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkMatchEntity {

    private UUID id;
    private UUID kbId;
    private UUID docId;
    private String title;
    /** Null for a chunk stored before heading paths were (ADR 075). */
    private String[] headingPath;
    private String content;
    private String documentName;
    private String kbName;
    private String docType;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private String[] apiVersions;
    private String[] errorCodes;

}
