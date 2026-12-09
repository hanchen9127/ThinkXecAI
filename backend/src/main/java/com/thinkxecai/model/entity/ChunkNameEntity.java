package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** A stored chunk's title with its document's and knowledge base's names; not a table. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChunkNameEntity {

    private UUID chunkId;
    private String title;
    private String documentName;
    private String kbName;

}
