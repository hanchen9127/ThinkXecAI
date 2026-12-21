package com.thinkxecai.agent.tool;

import com.thinkxecai.model.ToolFailureKind;

import java.util.Objects;

/**
 * Thrown by a tool when a call did not do what was asked (ADR 064). The message is exactly what the model
 * is told, so it can correct itself; the kind is stored with the result. It never ends the run.
 */
public class ToolCallFailure extends RuntimeException {

    private final ToolFailureKind kind;
    private final boolean outcomeUnknown;

    public ToolCallFailure(ToolFailureKind kind, String message) {
        this(kind, message, false);
    }

    private ToolCallFailure(ToolFailureKind kind, String message, boolean outcomeUnknown) {
        super(message, null, false, false);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.outcomeUnknown = outcomeUnknown;
    }

    /** A {@code TOOL_ERROR} whose action may have happened all the same, so an Agentic run never repeats the call. */
    public static ToolCallFailure outcomeUnknown(String message) {
        return new ToolCallFailure(ToolFailureKind.TOOL_ERROR, message, true);
    }

    public ToolFailureKind kind() {
        return kind;
    }

    public boolean isOutcomeUnknown() {
        return outcomeUnknown;
    }

}
