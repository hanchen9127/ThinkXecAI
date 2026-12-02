package com.thinkxecai.service.impl;

import com.thinkxecai.mapper.AgentMapper;
import com.thinkxecai.model.entity.RagModeCountEntity;
import com.thinkxecai.rag.mode.RagModeRegistry;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The RAG modes as the database uses them (ADR 071), checked once at startup: the {@code agent.rag_mode} column
 * default and every mode an agent stores must be registered, or startup stops naming each unregistered name and
 * how many agents store it, so an agent never fails at run time over its mode (ADR 070). Runs when the bean is
 * created, after the migrations (MyBatis waits for Flyway), and before the web server takes requests.
 * <p>
 * Keeps the default for the mode listing; it is read from the schema, never repeated in Java, so the migration
 * that changes the default changes the listing with it.
 */
@Component
public class RagModeCatalog {

    /**
     * PostgreSQL shows a text default as {@code 'NAIVE'::text}. Only a quoted text without quotes inside is read: mode
     * names are upper-case identifiers, so a default with a quote (shown doubled) could never be a registered mode,
     * and it stops startup here instead of being unescaped first.
     */
    private static final Pattern TEXT_DEFAULT = Pattern.compile("'([^']*)'(?:::[a-z ]+)?");

    private final String defaultMode;

    public RagModeCatalog(AgentMapper agentMapper, RagModeRegistry ragModes) {
        String columnDefault = agentMapper.selectRagModeColumnDefault();
        Matcher text = columnDefault == null ? null : TEXT_DEFAULT.matcher(columnDefault);
        if (text == null || !text.matches()) {
            throw new IllegalStateException("agent.rag_mode needs a text default naming a RAG mode, found: "
                    + columnDefault);
        }
        this.defaultMode = text.group(1);

        List<String> unregistered = new ArrayList<>();
        if (!ragModes.names().contains(defaultMode)) {
            unregistered.add(defaultMode + " (the default for new agents)");
        }
        for (RagModeCountEntity stored : agentMapper.countByRagMode()) {
            if (!ragModes.names().contains(stored.getRagMode())) {
                unregistered.add(stored.getRagMode() + " (" + stored.getAgents()
                        + (stored.getAgents() == 1 ? " agent)" : " agents)"));
            }
        }
        if (!unregistered.isEmpty()) {
            throw new IllegalStateException("Unregistered RAG modes in the database: " + String.join(", ", unregistered)
                    + "; registered: " + String.join(", ", ragModes.names()));
        }
    }

    /** The mode a new agent gets when its request names none: the column default, a registered mode. */
    public String defaultMode() {
        return defaultMode;
    }

}
