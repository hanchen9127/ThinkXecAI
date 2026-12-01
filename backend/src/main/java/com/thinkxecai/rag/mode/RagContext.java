package com.thinkxecai.rag.mode;

import java.util.List;
import java.util.UUID;

/**
 * What a mode knows about the run it plans for.
 *
 * @param knowledgeBaseIds the agent's allowed knowledge bases that still exist, in the agent's order
 */
public record RagContext(List<UUID> knowledgeBaseIds) {

    public RagContext {
        knowledgeBaseIds = knowledgeBaseIds == null ? List.of() : List.copyOf(knowledgeBaseIds);
    }

    public boolean hasKnowledgeBases() {
        return !knowledgeBaseIds.isEmpty();
    }

}
