package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * metadata holds the on-disk relative file path plus any other file details, as raw JSONB text; sourceMetadata
 * holds the file's front matter as raw JSONB text, null without one (ADR 075). Document responses do not show it;
 * the retrieval log shows five of its fields (ADR 091).
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DocumentEntity {

    private UUID id;
    private UUID kbId;
    private String name;
    private String metadata;
    private String sourceMetadata;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

}
