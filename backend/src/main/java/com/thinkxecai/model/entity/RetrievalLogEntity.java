package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Mirrors the retrieval_log table row-for-row. JSONB columns (filters, kb_ids, chunks, record_ids) are kept
 * as raw JSON text here; {@code RetrievalLogEntry} is the typed row.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RetrievalLogEntity {

    private UUID id;
    private UUID sessionId;
    private UUID triggerMessageId;
    private UUID toolMessageId;
    private String kind;
    private String mode;
    private String strategy;
    private String toolName;
    private String query;
    private String filters;
    private String kbIds;
    private String chunks;
    private String recordIds;
    private Integer durationMs;
    private LocalDateTime createdAt;

}
