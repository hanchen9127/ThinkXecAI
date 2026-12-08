package com.thinkxecai.model.entity;

import com.thinkxecai.common.LogText;
import com.thinkxecai.rag.embedding.EmbeddingIdentity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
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

    /**
     * Why this knowledge base's chunks cannot be compared with vectors of the {@code current} identity, one entry
     * per differing part; empty when they can. A knowledge base without chunks never mismatches (ADR 078).
     */
    public List<String> mismatches(EmbeddingIdentity current) {
        return hasChunks ? current.differences(recorded()) : List.of();
    }

    /** "name (id)", for the log; the name is a user's text, so a line break in it cannot start a forged line. */
    public String label() {
        return LogText.safe(name) + " (" + id + ")";
    }

    /** The recorded identity, or null when none is recorded (the columns are all set or all null). */
    public EmbeddingIdentity recorded() {
        return embeddingProvider == null ? null : new EmbeddingIdentity(embeddingProvider, embeddingModel,
                embeddingDigest, embeddingDimensions, embeddingInput);
    }

}
