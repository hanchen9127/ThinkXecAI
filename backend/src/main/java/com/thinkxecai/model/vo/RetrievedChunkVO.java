package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** One logged section, as the model saw it when it was retrieved (ADR 074). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetrievedChunkVO {

    private String chunkId;
    private String documentId;
    private String kbId;
    private String title;
    private String content;
    private String documentName;
    private String kbName;
    /** The final rank in the strategy's result, or the place in a read's result, from 1. */
    private Integer rank;
    /** Null for a section a knowledge tool read rather than searched: no stage ranked it. */
    @Nullable
    private ProvenanceVO provenance;
    /** Null when the document has none of these fields (ADR 091). */
    @Nullable
    private DocumentMetadataVO metadata;

}
