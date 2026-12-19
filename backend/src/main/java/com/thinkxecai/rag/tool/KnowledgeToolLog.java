package com.thinkxecai.rag.tool;

import com.thinkxecai.rag.retrieval.MetadataFilter;
import com.thinkxecai.rag.retrieval.RetrievedChunk;
import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The run's record of the knowledge tool call that just returned, passed in the tool context, as {@code DataToolLog}
 * is for the data tools. A tool puts its entry when it returned; the runtime takes it right after the call, to store
 * the call's kind ({@code TRUNCATED} for a cut result) and, when the entry is {@link Entry#logged()}, its
 * {@code KNOWLEDGE_TOOL} row once the result is saved. One instance belongs to one run.
 */
public final class KnowledgeToolLog {

    /** The key in the tool context. */
    public static final String CONTEXT_KEY = "knowledgeToolLog";

    /**
     * One call that returned.
     *
     * @param logged   whether it writes a row: a search or a read does, a document list does not
     * @param strategy the retrieval strategy of a search; null for the other tools
     * @param query    a search's text, or the other tools' arguments as JSON text
     */
    public record Entry(String toolName, boolean logged, String strategy, String query, MetadataFilter filters,
                        List<UUID> kbIds, List<RetrievedChunk> chunks, boolean truncated, int durationMs) {

        public Entry {
            Objects.requireNonNull(toolName, "toolName");
            Objects.requireNonNull(query, "query");
            Objects.requireNonNull(filters, "filters");
            kbIds = List.copyOf(kbIds);
            chunks = List.copyOf(chunks);
        }

    }

    private Entry pending;

    /** The run's log, which every knowledge tool call needs. */
    public static KnowledgeToolLog from(ToolContext toolContext) {
        KnowledgeToolLog log = in(toolContext);
        if (log == null) {
            throw new IllegalStateException("The knowledge tool was called without the run's knowledge-tool log");
        }
        return log;
    }

    /** The run's log, or null when the context has none. */
    public static KnowledgeToolLog in(ToolContext toolContext) {
        Object value = toolContext == null ? null : toolContext.getContext().get(CONTEXT_KEY);
        return value instanceof KnowledgeToolLog log ? log : null;
    }

    void put(Entry entry) {
        pending = Objects.requireNonNull(entry, "entry");
    }

    /** The entry of the call that just returned, or null; it is removed. */
    public Entry take() {
        Entry entry = pending;
        pending = null;
        return entry;
    }

}
