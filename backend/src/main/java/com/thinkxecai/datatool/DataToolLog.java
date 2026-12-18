package com.thinkxecai.datatool;

import org.springframework.ai.chat.model.ToolContext;

import java.util.List;
import java.util.Objects;

/**
 * The run's record of the data-tool call that just ran, passed in the tool context (ADR 094). A
 * {@link DataToolCallback} puts the entry of a call whose query ran; the runtime takes it right after the call, to
 * store the call's kind ({@code TRUNCATED} for a cut result) and, once the result is saved, its {@code DATA_TOOL}
 * log row. Spring AI runs a reply's calls one at a time, so one pending entry is enough; one instance belongs to one
 * run.
 */
public final class DataToolLog {

    /** The key in the tool context. */
    public static final String CONTEXT_KEY = "dataToolLog";

    /**
     * One call whose query ran.
     *
     * @param query the arguments with the time used, as JSON text
     */
    public record Entry(String toolName, String query, List<String> recordIds, boolean truncated, int durationMs) {

        public Entry {
            Objects.requireNonNull(toolName, "toolName");
            Objects.requireNonNull(query, "query");
            recordIds = List.copyOf(recordIds);
        }

    }

    private Entry pending;

    /** The run's log, which every pack tool call needs. */
    public static DataToolLog from(ToolContext toolContext) {
        DataToolLog log = in(toolContext);
        if (log == null) {
            throw new IllegalStateException("The data tool was called without the run's data-tool log");
        }
        return log;
    }

    /** The run's log, or null when the context has none. */
    public static DataToolLog in(ToolContext toolContext) {
        Object value = toolContext == null ? null : toolContext.getContext().get(CONTEXT_KEY);
        return value instanceof DataToolLog log ? log : null;
    }

    void put(Entry entry) {
        pending = Objects.requireNonNull(entry, "entry");
    }

    /** The entry of the call that just ran, or null if its query did not run; forgets it. */
    public Entry take() {
        Entry entry = pending;
        pending = null;
        return entry;
    }

}
