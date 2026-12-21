package com.thinkxecai.rag.tool;

import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.springframework.ai.chat.model.ToolContext;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The sections whose text the run's knowledge tools have given the model, so a later call refers to them instead of
 * sending them again (ADR 098): nothing leaves a run's memory while it runs. Passed in the tool context; one instance
 * belongs to one run.
 */
public final class ReturnedSections {

    /** The key in the tool context. */
    public static final String CONTEXT_KEY = "returnedSections";

    private final Set<UUID> ids = new HashSet<>();

    /** The run's returned sections, which every knowledge tool call needs. */
    public static ReturnedSections from(ToolContext toolContext) {
        Object value = toolContext == null ? null : toolContext.getContext().get(CONTEXT_KEY);
        if (value instanceof ReturnedSections returned) {
            return returned;
        }
        throw new IllegalStateException("The knowledge tool was called without the run's returned sections");
    }

    boolean contains(UUID sectionId) {
        return ids.contains(sectionId);
    }

    /** Called once a call's answer is written, so a call that fails adds none. */
    void add(List<RetrievedChunk> sections) {
        sections.forEach(section -> ids.add(section.chunkId()));
    }

}
