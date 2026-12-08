package com.thinkxecai.model.entity;

import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** A knowledge base's recorded embedding identity and whether it holds chunks (ADR 078); read-only. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class KnowledgeBaseIdentityEntity {

    private UUID id;
    private String name;
    private boolean hasChunks;
    private String embeddingProvider;
    private String embeddingModel;
    private String embeddingDigest;
    private Integer embeddingDimensions;
    private String embeddingInput;

    /** The recorded identity, or null when none is recorded (the columns are all set or all null). */
    public EmbeddingIdentity recorded() {
        return embeddingProvider == null ? null : new EmbeddingIdentity(embeddingProvider, embeddingModel,
                embeddingDigest, embeddingDimensions, embeddingInput);
    }

}
