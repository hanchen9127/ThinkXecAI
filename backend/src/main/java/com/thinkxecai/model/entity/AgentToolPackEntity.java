package com.thinkxecai.model.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** One pack name an agent lists, with the agent, for the startup check of stored packs (ADR 083). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolPackEntity {

    private UUID agentId;
    private String agentName;
    private String pack;

}
