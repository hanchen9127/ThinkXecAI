package com.thinkxecai.service.impl;

import com.thinkxecai.common.LogText;
import com.thinkxecai.datatool.DataToolPackRegistry;
import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.model.entity.AgentToolPackEntity;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The data tool packs as the database uses them, checked once at startup like the stored RAG modes (ADR 071,
 * 083): every pack an agent lists must be registered, or startup stops naming each agent and pack, so a removed
 * pack never leaves an agent with tools that silently went away. Runs when the bean is created, after the
 * migrations, and before the web server takes requests.
 */
@Component
public class ToolPackCatalog {

    public ToolPackCatalog(AgentMapper agentMapper, DataToolPackRegistry packs) {
        List<String> unregistered = agentMapper.listAllowedToolPacks().stream()
                .filter(stored -> !packs.names().contains(stored.getPack()))
                .map(ToolPackCatalog::describe)
                .toList();
        if (!unregistered.isEmpty()) {
            throw new IllegalStateException("Unregistered data tool packs in the database: "
                    + String.join(", ", unregistered) + "; registered: " + String.join(", ", packs.names()));
        }
    }

    private static String describe(AgentToolPackEntity stored) {
        // Agent names are typed by people: kept to one line, as in every log.
        return LogText.safe(stored.getPack()) + " (agent " + LogText.safe(stored.getAgentName()) + ", "
                + stored.getAgentId() + ")";
    }

}
