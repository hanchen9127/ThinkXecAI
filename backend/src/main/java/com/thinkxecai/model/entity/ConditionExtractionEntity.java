package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** Mirrors the condition_extraction table: one user message read for case conditions (ADR 096 §4). */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConditionExtractionEntity {

    private UUID id;
    private UUID sessionId;
    private UUID messageId;
    /** {@code OK} or {@code FAILED}. */
    private String status;
    private LocalDateTime createdAt;

}
