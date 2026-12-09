package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;

/**
 * A chunk an evaluation names, by id, with its title, document, and knowledge base as stored when read; each null when
 * the chunk is no longer stored (a document deleted or uploaded again since).
 */
public record ChunkRefVO(String chunkId, @Nullable String title, @Nullable String documentName,
                         @Nullable String kbName) {
}
