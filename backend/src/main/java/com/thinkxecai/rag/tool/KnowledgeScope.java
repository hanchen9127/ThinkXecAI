package com.thinkxecai.rag.tool;

import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.UUID;

/**
 * The knowledge bases a run's knowledge tools may read: the agent's allowed ones that still exist, in its order. Put
 * in the tool context by the runtime, never given by the model.
 */
public record KnowledgeScope(List<UUID> knowledgeBaseIds) {

    /** The key in the tool context. */
    public static final String CONTEXT_KEY = "knowledgeScope";

    public KnowledgeScope {
        knowledgeBaseIds = List.copyOf(knowledgeBaseIds);
    }

    /** The run's scope, which every knowledge tool call needs. */
    public static KnowledgeScope from(ToolContext toolContext) {
        Object value = toolContext == null ? null : toolContext.getContext().get(CONTEXT_KEY);
        if (value instanceof KnowledgeScope scope) {
            return scope;
        }
        throw new IllegalStateException("The knowledge tool was called without the run's knowledge bases");
    }

}
