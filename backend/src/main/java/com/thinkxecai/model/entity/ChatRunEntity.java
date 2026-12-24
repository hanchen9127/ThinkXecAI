package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** A chat run (ADR 102); status and outcome mirror the CHECK constraints' raw text values. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatRunEntity {
    private UUID id;
    private UUID sessionId;
    private UUID messageId;
    private UUID requestId;
    private String status;
    private String outcome;
    private int steps;
    private int modelCalls;
    private LocalDateTime queuedAt;
    private LocalDateTime startedAt;
    private LocalDateTime endedAt;
}
