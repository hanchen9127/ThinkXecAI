package com.thinkxecai.model.entity;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

/** A chat as the overview lists it, with its agent's name; both null when the agent was deleted (ADR 105). */
@Data
public class OverviewChatEntity {

    private UUID id;
    private String title;
    private UUID agentId;
    private String agentName;
    private LocalDateTime updatedAt;

}
