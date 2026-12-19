package com.thinkxecai.model.vo;

import jakarta.annotation.Nullable;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import com.thinkxecai.model.RetrievalLogEntry;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A retrieval_log row as the API lists it (ADR 074). {@code toolMessageId} and {@code toolName} belong to
 * {@code DATA_TOOL} and {@code KNOWLEDGE_TOOL} rows, {@code recordIds} to {@code DATA_TOOL} rows only; each is null
 * where it does not belong.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetrievalLogVO {

    private String id;
    private String sessionId;
    private String triggerMessageId;
    @Nullable
    private String toolMessageId;
    private RetrievalLogEntry.Kind kind;
    private String mode;
    @Nullable
    private String strategy;
    @Nullable
    private String toolName;
    private String query;
    private MetadataFilterVO filters;
    private List<String> kbIds;
    private List<RetrievedChunkVO> chunks;
    @Nullable
    private List<String> recordIds;
    private Integer durationMs;
    /** UTC, without offset (ADR 034). */
    private LocalDateTime createdAt;

}
