package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One embedded chunk_bge_m3 row: a parsed Markdown section plus its bge-m3 embedding and its place in the document
 * (ADR 075). sectionNo and headingPath are null for chunks stored before front-matter support. A chunk carries no
 * front matter: that stays on its document.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkEntity {

    private UUID id;
    private UUID kbId;
    private UUID docId;
    private String title;
    private String content;
    private float[] embedding;
    private Integer sectionNo;
    private String[] headingPath;
    private LocalDateTime createdAt;

}
